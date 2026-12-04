package com.scaller.premium.audio

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToneProviderTest {
    @Test
    fun publicToneUrisKeepGeneratedNotificationAndLegacyAudio() {
        val context = context()
        val provider = context.packageManager.resolveContentProvider("${context.packageName}.tones", 0)
        assertNotNull(provider)
        assertTrue("System sound playback can read the public original tones", provider!!.exported)
        assertTrue("Sound source remains available before first unlock", provider.directBootAware)
        for (tone in ToneCatalog.notificationTones + ToneCatalog.retiredRingtones) {
            val uri = ToneUris.forTone(context.packageName, tone)
            assertEquals("audio/wav", context.contentResolver.getType(uri))
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null).use { cursor ->
                assertNotNull(cursor)
                assertTrue(cursor!!.moveToFirst())
                assertEquals("S Caller - ${tone.title}.wav", cursor.getString(0))
                assertEquals(ToneComposer.byteCount(tone).toLong(), cursor.getLong(1))
                assertFalse(cursor.moveToNext())
            }
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertEquals(ToneComposer.byteCount(tone), bytes.size)
            assertEquals("RIFF", bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII))
            val decoder = MediaMetadataRetriever()
            try {
                decoder.setDataSource(context, uri)
                val duration = checkNotNull(decoder.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
                assertTrue("Android decodes ${tone.id} at its intended duration: $duration",
                    kotlin.math.abs(duration - tone.durationMillis) <= 50L)
            } finally { decoder.release() }
        }
    }

    @Test
    fun publicProviderRejectsUnknownPathsFiltersAndAllWriteModes() {
        val context = context()
        val uri = ToneUris.forTone(context.packageName, ToneCatalog.notificationTones.first())
        val resolver = context.contentResolver
        val before = resolver.openInputStream(uri)!!.use { it.readBytes() }
        val invalid = listOf(
            Uri.parse("content://${context.packageName}.tones/v1/../../shared_prefs/premium_preferences.xml"),
            Uri.parse("content://${context.packageName}.tones/v1/%2e%2e%2fprivate.wav"),
            Uri.parse("content://${context.packageName}.tones/v2/emerald_orbit.wav"),
            uri.buildUpon().appendQueryParameter("path", "/data/private").build(),
            uri.buildUpon().fragment("other").build(),
        )
        for (candidate in invalid) {
            assertNull(ToneUris.read(context.packageName, candidate))
            assertTrue(runCatching { resolver.openInputStream(candidate)?.use { it.read() } }.isFailure)
        }
        for (mode in listOf("w", "wt", "wa", "rw", "rwt")) {
            assertTrue("Refuse write mode $mode", runCatching { resolver.openFileDescriptor(uri, mode)?.close() }.isFailure)
        }
        assertTrue(runCatching { resolver.insert(uri, ContentValues()) }.isFailure)
        assertTrue(runCatching { resolver.update(uri, ContentValues(), null, null) }.isFailure)
        assertTrue(runCatching { resolver.delete(uri, null, null) }.isFailure)
        assertTrue(runCatching { resolver.query(uri, arrayOf("_data"), null, null, null)?.close() }.isFailure)
        assertTrue(runCatching { resolver.query(uri, null, "1=1", null, null)?.close() }.isFailure)
        assertArrayEquals(before, resolver.openInputStream(uri)!!.use { it.readBytes() })
    }

    @Test
    fun explicitSetChangesBothDefaultsAndSystemCache_thenRestoresPreviousSounds() = runBlocking {
        val context = disposableContext()
        assertTrue("Emulator runner must grant WRITE_SETTINGS before this test", Settings.System.canWrite(context))
        val previous = ToneKind.entries.associateWith { RingtoneManager.getActualDefaultRingtoneUri(context, ToneDefaults.type(it)) }
        try {
            for (kind in ToneKind.entries) {
                val tone = if (kind == ToneKind.RINGTONE) ToneCatalog.retiredRingtones.first() else ToneCatalog.notificationTones.first()
                val result = ToneDefaults.apply(context, tone)
                assertEquals(result.message, ToneApplyStatus.APPLIED, result.status)
                assertEquals(tone.id, ToneDefaults.currentId(context, kind))
                if (Build.VERSION.SDK_INT >= 29) {
                    val symbolic = RingtoneManager.getDefaultUri(ToneDefaults.type(kind))
                    val actualBytes = checkNotNull(RingtoneManager.openDefaultRingtoneUri(context, symbolic))
                        .use { it.createInputStream().use { stream -> stream.readBytes() } }
                    assertArrayEquals("The selected tone is also in Android's default-sound cache",
                        ToneFiles.generated(context, tone).readBytes(), actualBytes)
                }
            }
            val beforeInvalid = ToneKind.entries.associateWith { RingtoneManager.getActualDefaultRingtoneUri(context, ToneDefaults.type(it)) }
            val invalid = ToneCatalog.notificationTones.first().copy(id = "not_a_tone")
            assertEquals(ToneApplyStatus.FAILED, ToneDefaults.apply(context, invalid).status)
            assertEquals(beforeInvalid, ToneKind.entries.associateWith { RingtoneManager.getActualDefaultRingtoneUri(context, ToneDefaults.type(it)) })
        } finally {
            previous.forEach { (kind, uri) -> RingtoneManager.setActualDefaultRingtoneUri(context, ToneDefaults.type(kind), uri) }
            assertEquals("Every original sound must be restored even if the test fails", previous,
                ToneKind.entries.associateWith { RingtoneManager.getActualDefaultRingtoneUri(context, ToneDefaults.type(it)) })
        }
    }

    private fun context(): Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun disposableContext(): Context {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command),
        ).bufferedReader().use { it.readText().trim() }
        val context = context()
        assertEquals("com.scaller.premium.preview", context.packageName)
        assertEquals("Never change sounds on a real phone during tests", "1", shell("getprop ro.kernel.qemu"))
        assertEquals("Only the isolated emulator owner is supported", "0", shell("am get-current-user"))
        return context
    }
}
