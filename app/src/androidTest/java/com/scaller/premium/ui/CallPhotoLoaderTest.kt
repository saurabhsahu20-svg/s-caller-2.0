package com.scaller.premium.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Native decoder fixtures use private cache files; no real contact or call is changed. */
@RunWith(AndroidJUnit4::class)
class CallPhotoLoaderTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val uri = "content://synthetic.call.photo/fixture"

    @Test fun fullSizeDecodeIsBoundedRunsOffCallerThreadAndClosesEveryStream() = runBlocking {
        val file = File.createTempFile("call-photo-large-", ".png", context.cacheDir)
        val original = Bitmap.createBitmap(2400, 1800, Bitmap.Config.ARGB_8888)
        try {
            original.eraseColor(Color.rgb(20, 180, 120))
            file.outputStream().use { assertTrue(original.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { original.recycle() }
        val opened = AtomicInteger()
        val closed = AtomicInteger()
        val callerThread = Thread.currentThread()
        try {
            val photo = requireNotNull(loadCallPhoto(uri) {
                assertNotSame("Provider reads leave the calling thread", callerThread, Thread.currentThread())
                assertNotEquals("Provider reads stay off the UI thread", Looper.getMainLooper(), Looper.myLooper())
                opened.incrementAndGet()
                object : FilterInputStream(file.inputStream()) {
                    override fun close() { try { super.close() } finally { closed.incrementAndGet() } }
                }
            })
            val bitmap = photo.asAndroidBitmap()
            assertEquals(1200, bitmap.width)
            assertEquals(900, bitmap.height)
            assertTrue(bitmap.width.toLong() * bitmap.height <= CALL_PHOTO_MAX_PIXELS)
            assertTrue(bitmap.width <= CALL_PHOTO_MAX_SIDE && bitmap.height <= CALL_PHOTO_MAX_SIDE)
            assertEquals("Bounds, EXIF and image streams all close", opened.get(), closed.get())
            assertTrue(opened.get() >= 2)
        } finally { file.delete() }
    }

    @Test fun unsupportedUrisAndUnavailableProviderImagesFallBackWithoutCrashing() = runBlocking {
        var opens = 0
        for (invalid in listOf(null, "", "https://example.com/face.jpg", "file:///face.jpg", "content:invalid")) {
            assertNull(loadCallPhoto(invalid) { opens++; error("Must not open unsupported URI") })
        }
        assertEquals(0, opens)
        assertNull(loadCallPhoto(uri) { throw SecurityException("Synthetic permission refusal") })
        assertNull(loadCallPhoto(uri) { throw IOException("Synthetic missing photo") })
        assertNull(loadCallPhoto(uri) { null })
        assertNull(loadCallPhoto(uri) { ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)) })
        val absent = "content://com.scaller.premium.synthetic.missing.provider/photo"
        assertNull(loadCallPhoto(absent, context.contentResolver::openInputStream))
    }

    @Test fun cancellationIsPropagatedRatherThanConvertedIntoAnImageFailure() = runBlocking {
        try {
            loadCallPhoto(uri) { throw CancellationException("Caller changed") }
            fail("A cancelled caller-photo request must stay cancelled")
        } catch (expected: CancellationException) {
            assertEquals("Caller changed", expected.message)
        }
    }

    @Test fun jpegRotationAndMirroringAreAppliedByTheSameNativeDecoderOnEveryApi() = runBlocking {
        val corners = listOf(
            listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW),
            listOf(Color.GREEN, Color.RED, Color.YELLOW, Color.BLUE),
            listOf(Color.YELLOW, Color.BLUE, Color.GREEN, Color.RED),
            listOf(Color.BLUE, Color.YELLOW, Color.RED, Color.GREEN),
            listOf(Color.RED, Color.BLUE, Color.GREEN, Color.YELLOW),
            listOf(Color.BLUE, Color.RED, Color.YELLOW, Color.GREEN),
            listOf(Color.YELLOW, Color.GREEN, Color.BLUE, Color.RED),
            listOf(Color.GREEN, Color.YELLOW, Color.RED, Color.BLUE),
        )
        for (orientation in 1..8) {
            val file = orientedFixture(orientation)
            try {
                val bitmap = requireNotNull(loadCallPhoto(uri) { file.inputStream() }).asAndroidBitmap()
                assertEquals("Width after orientation $orientation", if (orientation >= 5) 64 else 96, bitmap.width)
                assertEquals("Height after orientation $orientation", if (orientation >= 5) 96 else 64, bitmap.height)
                val points = listOf(1 to 1, 3 to 1, 1 to 3, 3 to 3)
                points.forEachIndexed { index, (x, y) ->
                    val actual = bitmap.getPixel(bitmap.width * x / 4, bitmap.height * y / 4)
                    val expected = corners[orientation - 1][index]
                    assertTrue("Orientation $orientation corner $index has the expected color",
                        abs(Color.red(actual) - Color.red(expected)) < 35 &&
                            abs(Color.green(actual) - Color.green(expected)) < 35 &&
                            abs(Color.blue(actual) - Color.blue(expected)) < 35)
                }
            } finally { file.delete() }
        }
    }

    @Test fun changingCallerOrUriHidesTheOldPhotoAndLateCancelledWorkCannotReplaceTheCurrentPhoto() {
        val red = solidPhoto(Color.RED)
        val blue = solidPhoto(Color.BLUE)
        val green = solidPhoto(Color.GREEN)
        val requested = mutableStateOf<Pair<String?, String?>>("first" to "$uri/red")
        val redLoads = AtomicInteger()
        val lateStarted = CountDownLatch(1)
        val lateFinished = CountDownLatch(1)
        val releaseLate = CompletableDeferred<Unit>()
        val frames = ConcurrentLinkedQueue<String>()
        val decoder = CallPhotoDecoder { requestedUri ->
            if (requestedUri.endsWith("blue")) blue
            else if (redLoads.incrementAndGet() == 1) red
            else {
                lateStarted.countDown()
                try {
                    // Emulate a provider finishing after cancellation; the state layer must ignore it.
                    withContext(NonCancellable) { releaseLate.await() }
                    green
                } finally { lateFinished.countDown() }
            }
        }
        try {
            compose.setContent {
                val request = requested.value
                val photo = rememberDecodedCallPhoto(request.first, request.second, decoder)
                val color = when (photo) { red -> "red"; blue -> "blue"; green -> "green"; else -> "none" }
                val frame = "${request.first}:$color"
                SideEffect { frames.add(frame) }
                Text(frame)
            }
            compose.onNodeWithText("first:red").assertIsDisplayed()
            compose.runOnIdle { requested.value = "second" to "$uri/red" }
            compose.waitUntil(3_000) { lateStarted.count == 0L }
            compose.onNodeWithText("second:none").assertIsDisplayed()
            compose.runOnIdle { requested.value = "second" to "$uri/blue" }
            compose.onNodeWithText("second:blue").assertIsDisplayed()
            releaseLate.complete(Unit)
            compose.waitUntil(3_000) { lateFinished.count == 0L }
            compose.onNodeWithText("second:blue").assertIsDisplayed()
            compose.runOnIdle { requested.value = null to "$uri/blue" }
            compose.onNodeWithText("null:none").assertIsDisplayed()
            assertFalse("No committed frame reuses the previous caller's bitmap", frames.contains("second:red"))
            assertFalse("A late cancelled provider result never becomes visible", frames.any { it.endsWith(":green") })
            assertFalse("An ended call cannot keep a photo", frames.contains("null:blue"))
        } finally { releaseLate.complete(Unit) }
    }

    private fun solidPhoto(color: Int): ImageBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
        eraseColor(color)
    }.asImageBitmap()

    private fun orientedFixture(orientation: Int): File {
        val file = File.createTempFile("call-photo-orientation-", ".jpg", context.cacheDir)
        val bitmap = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val paint = Paint()
            listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW).forEachIndexed { index, color ->
                paint.color = color
                val left = (index % 2 * 48).toFloat()
                val top = (index / 2 * 32).toFloat()
                canvas.drawRect(left, top, left + 48f, top + 32f, paint)
            }
            val jpeg = ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 100, output))
                output.toByteArray()
            }
            check(jpeg.size > 2 && jpeg[0] == 0xff.toByte() && jpeg[1] == 0xd8.toByte()) {
                "The synthetic bitmap must encode as an actual JPEG with a start-of-image marker"
            }
            // Insert a standard APP1 segment after SOI: Exif ID, big-endian TIFF header,
            // and one primary-IFD SHORT orientation tag. Construct it independently of
            // the compatibility EXIF reader so all eight expected values remain meaningful.
            val app1 = ByteBuffer.allocate(36).order(ByteOrder.BIG_ENDIAN).apply {
                put(0xff.toByte()).put(0xe1.toByte()) // APP1 marker
                putShort(34) // Segment length includes the length field, not the marker.
                put(byteArrayOf(0x45, 0x78, 0x69, 0x66, 0, 0)) // Exif followed by two zero bytes
                putShort(0x4d4d).putShort(42).putInt(8) // MM, TIFF magic, first IFD offset
                putShort(1) // One directory entry
                putShort(0x0112).putShort(3).putInt(1) // Orientation, SHORT, one value
                putShort(orientation.toShort()).putShort(0) // Inline value and padding
                putInt(0) // No following IFD
            }.array()
            file.outputStream().use { output ->
                output.write(jpeg, 0, 2)
                output.write(app1)
                output.write(jpeg, 2, jpeg.size - 2)
            }
            assertTrue("Compact EXIF fixture must stay under 5,000 bytes to cover the short-JPEG regression",
                file.length() < 5_000L)
            val recordedOrientation = file.inputStream().use { input ->
                ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, -1)
            }
            assertEquals("Compatibility EXIF reader recognizes the fixture orientation", orientation, recordedOrientation)
            return file
        } catch (failure: Throwable) {
            file.delete()
            throw failure
        } finally { bitmap.recycle() }
    }
}
