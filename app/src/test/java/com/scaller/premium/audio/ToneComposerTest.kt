package com.scaller.premium.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

class ToneComposerTest {
    @Test
    fun catalogOffersTenImportedCallingTonesAndFiveNotificationTones() {
        assertEquals(10, ToneCatalog.forKind(ToneKind.RINGTONE).size)
        assertEquals(5, ToneCatalog.forKind(ToneKind.NOTIFICATION).size)
        assertEquals(15, ToneCatalog.all.map { it.id }.toSet().size)
        assertEquals(15, ToneCatalog.all.map { it.title }.toSet().size)
        assertTrue(ToneCatalog.all.all { it.id.matches(Regex("[a-z_]+")) })
        assertTrue(ToneCatalog.forKind(ToneKind.RINGTONE).all { it.durationMillis == 30_000 })
        assertTrue(ToneCatalog.importedRingtones.all { ToneCatalog.expectedFileName(it)?.endsWith("_30s.mp3") == true })
        assertTrue(ToneCatalog.forKind(ToneKind.NOTIFICATION).all { it.durationMillis in 800..1_600 })
    }

    @Test
    fun allAudioHasValidPcmHeadersDistinctSoundAndBoundedSmoothSamples() {
        val hashes = mutableSetOf<String>()
        for (tone in ToneCatalog.notificationTones + ToneCatalog.retiredRingtones) {
            val bytes = ToneComposer.compose(tone)
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(ToneComposer.byteCount(tone), bytes.size)
            assertEquals("RIFF", bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII))
            assertEquals(bytes.size - 8, buffer.getInt(4))
            assertEquals("WAVEfmt ", bytes.copyOfRange(8, 16).toString(Charsets.US_ASCII))
            assertEquals(16, buffer.getInt(16))
            assertEquals(1, buffer.getShort(20).toInt())
            assertEquals(1, buffer.getShort(22).toInt())
            assertEquals(ToneComposer.SAMPLE_RATE, buffer.getInt(24))
            assertEquals(ToneComposer.SAMPLE_RATE * 2, buffer.getInt(28))
            assertEquals(16, buffer.getShort(34).toInt())
            assertEquals("data", bytes.copyOfRange(36, 40).toString(Charsets.US_ASCII))
            assertEquals(bytes.size - 44, buffer.getInt(40))
            val samples = (44 until bytes.size step 2).map { buffer.getShort(it).toInt() }
            val peak = samples.maxOf { abs(it) }
            val rms = sqrt(samples.sumOf { it.toDouble() * it } / samples.size)
            assertTrue("${tone.id} is audible without digital clipping: $peak", peak in 19_000..20_400)
            assertTrue("${tone.id} is not mostly silence: $rms", rms > 900.0)
            assertEquals("The file starts smoothly", 0, samples.first())
            assertEquals("The file ends smoothly", 0, samples.last())
            hashes += MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        }
        assertEquals("Each generated legacy WAV is unique", 10, hashes.size)
    }

    @Test
    fun aSavedToneAlwaysRegeneratesTheSameBytes() {
        for (id in listOf("emerald_orbit", "mint_drop")) {
            val tone = checkNotNull(ToneCatalog.find(id))
            assertArrayEquals(ToneComposer.compose(tone), ToneComposer.compose(tone))
        }
    }

    @Test
    fun callerCannotRequestAnUnknownOrUnboundedComposition() {
        val known = ToneCatalog.notificationTones.first()
        for (invalid in listOf(known.copy(id = "../private"), known.copy(durationMillis = Int.MAX_VALUE), known.copy(kind = ToneKind.NOTIFICATION))) {
            assertThrows(IllegalArgumentException::class.java) { ToneComposer.compose(invalid) }
        }
    }
}
