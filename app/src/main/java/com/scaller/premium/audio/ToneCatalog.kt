package com.scaller.premium.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ToneKind { RINGTONE, NOTIFICATION }

data class ToneSpec(
    val id: String,
    val title: String,
    val description: String,
    val kind: ToneKind,
    val durationMillis: Int,
)

/** Original S Caller compositions. Versioned identifiers keep installed sound URIs stable. */
object ToneCatalog {
    const val VERSION = "v1"
    val all: List<ToneSpec> = listOf(
        ToneSpec("emerald_orbit", "Emerald Orbit", "Premium bright chime · clear and forward", ToneKind.RINGTONE, 8_400),
        ToneSpec("aurora_keys", "Aurora Keys", "Warm flagship keys · bold and balanced", ToneKind.RINGTONE, 9_200),
        ToneSpec("neon_cascade", "Neon Cascade", "Crisp melodic alert · lively and distinct", ToneKind.RINGTONE, 8_000),
        ToneSpec("lunar_bell", "Lunar Bell", "Wide bell melody · detailed and present", ToneKind.RINGTONE, 9_600),
        ToneSpec("velvet_pulse", "Velvet Pulse", "Prominent double pulse · smooth and clear", ToneKind.RINGTONE, 8_800),
        ToneSpec("signature_chime", "Signature Chime", "Bright professional bell · standout alert", ToneKind.RINGTONE, 8_400),
        ToneSpec("mint_drop", "Mint Drop", "A short, soft glass drop", ToneKind.NOTIFICATION, 1_050),
        ToneSpec("glass_note", "Glass Note", "Two bright, clean notes", ToneKind.NOTIFICATION, 1_300),
        ToneSpec("orbit_ping", "Orbit Ping", "A smooth rising chime", ToneKind.NOTIFICATION, 1_500),
        ToneSpec("soft_spark", "Soft Spark", "A gentle three-note sparkle", ToneKind.NOTIFICATION, 1_350),
        ToneSpec("twin_pearl", "Twin Pearl", "Two warm, rounded taps", ToneKind.NOTIFICATION, 1_550),
    )

    fun forKind(kind: ToneKind): List<ToneSpec> = all.filter { it.kind == kind }
    fun find(id: String?): ToneSpec? = all.firstOrNull { it.id == id }
}

/**
 * Generates bounded, mono PCM WAV audio without downloads, recordings or third-party music.
 * Called on a worker thread; both the system sound provider and preview use the same bytes.
 */
object ToneComposer {
    const val SAMPLE_RATE = 24_000
    const val HEADER_BYTES = 44
    private const val PEAK = .84
    private enum class Voice { GLASS, KEYS, PLUCK, BELL, WARM }
    private data class Note(val at: Double, val midi: Int, val length: Double, val voice: Voice, val gain: Double = 1.0)

    fun byteCount(tone: ToneSpec): Int = HEADER_BYTES + SAMPLE_RATE * tone.durationMillis / 1_000 * 2

    fun compose(tone: ToneSpec): ByteArray {
        require(ToneCatalog.find(tone.id) == tone) { "Unknown tone composition" }
        val samples = FloatArray(SAMPLE_RATE * tone.durationMillis / 1_000)
        for (note in score(tone.id)) {
            val frequency = 440.0 * StrictMath.pow(2.0, (note.midi - 69) / 12.0)
            val start = (note.at * SAMPLE_RATE).roundToInt()
            val count = (note.length * SAMPLE_RATE).roundToInt()
            for (offset in 0 until count.coerceAtMost(samples.size - start).coerceAtLeast(0)) {
                val t = offset.toDouble() / SAMPLE_RATE
                val life = offset.toDouble() / count
                val attack = (t / .012).coerceIn(0.0, 1.0)
                val release = ((1.0 - life) / .20).coerceIn(0.0, 1.0)
                val phase = 2.0 * Math.PI * frequency * t
                val envelope = attack * release * StrictMath.exp(-t * when (note.voice) {
                    Voice.KEYS -> 2.0; Voice.PLUCK -> 4.6; Voice.WARM -> 3.1; else -> 2.6
                })
                fun sine(multiplier: Double) = StrictMath.sin(phase * multiplier)
                val value = when (note.voice) {
                    Voice.GLASS -> sine(1.0) + .27 * sine(2.0) * StrictMath.exp(-t * 4.0) + .13 * sine(3.01) * StrictMath.exp(-t * 6.0)
                    Voice.KEYS -> sine(1.0) + .30 * sine(2.0) * StrictMath.exp(-t * 3.0) + .12 * sine(3.0) * StrictMath.exp(-t * 5.0)
                    Voice.PLUCK -> sine(1.0) + .32 * sine(2.0) * StrictMath.exp(-t * 8.0) + .10 * sine(4.0) * StrictMath.exp(-t * 9.0)
                    Voice.BELL -> sine(1.0) + .22 * sine(2.76) * StrictMath.exp(-t * 4.0) + .08 * sine(4.07) * StrictMath.exp(-t * 7.0)
                    Voice.WARM -> sine(1.0) + .17 * sine(2.0) + .07 * sine(3.0) * StrictMath.exp(-t * 4.0)
                }
                samples[start + offset] += (note.gain * envelope * value).toFloat()
            }
        }
        // Two quiet, feed-forward reflections add space without a long ringing tail.
        val dry = samples.copyOf()
        for ((delaySeconds, gain) in listOf(.113 to .17f, .229 to .08f)) {
            val delay = (delaySeconds * SAMPLE_RATE).roundToInt()
            for (index in delay until samples.size) samples[index] += dry[index - delay] * gain
        }
        val fade = (SAMPLE_RATE * .035).roundToInt()
        for (i in 0 until fade) {
            val gain = i.toFloat() / fade
            samples[i] *= gain
            samples[samples.lastIndex - i] *= gain
        }
        val maximum = samples.maxOf { abs(it) }.toDouble().coerceAtLeast(.0001)
        val output = ByteBuffer.allocate(byteCount(tone)).order(ByteOrder.LITTLE_ENDIAN)
        output.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(output.capacity() - 8)
        output.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
        output.putShort(1).putShort(1).putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
        output.put("data".toByteArray(Charsets.US_ASCII)).putInt(samples.size * 2)
        for (sample in samples) output.putShort((sample / maximum * PEAK * Short.MAX_VALUE).roundToInt().toShort())
        return output.array()
    }

    private fun score(id: String): List<Note> = buildList {
        fun phrase(start: Double, notes: List<Int>, spacing: Double, length: Double, voice: Voice, gain: Double = 1.0) {
            notes.forEachIndexed { index, midi -> add(Note(start + index * spacing, midi, length, voice, gain)) }
        }
        when (id) {
            "emerald_orbit" -> {
                phrase(.06, listOf(76, 83, 80, 78, 83, 80), .36, 1.05, Voice.GLASS)
                phrase(4.08, listOf(76, 80, 83, 88, 83, 80), .36, 1.10, Voice.GLASS)
                phrase(.06, listOf(52, 59), 1.08, 1.5, Voice.WARM, .18)
                phrase(4.08, listOf(52, 59), 1.08, 1.5, Voice.WARM, .18)
            }
            "aurora_keys" -> {
                phrase(.06, listOf(69, 73, 76, 81, 78, 76), .43, 1.35, Voice.KEYS)
                phrase(4.45, listOf(69, 76, 73, 81, 83, 81), .43, 1.35, Voice.KEYS)
                phrase(.06, listOf(45, 52), 1.29, 1.7, Voice.WARM, .17)
                phrase(4.45, listOf(45, 52), 1.29, 1.7, Voice.WARM, .17)
            }
            "neon_cascade" -> {
                phrase(.06, listOf(73, 76, 80, 83, 80, 78, 76, 80), .25, .78, Voice.PLUCK)
                phrase(3.95, listOf(73, 80, 83, 85, 83, 80, 78, 76), .25, .82, Voice.PLUCK)
            }
            "lunar_bell" -> {
                phrase(.06, listOf(67, 74, 81, 79), .61, 1.75, Voice.BELL)
                phrase(4.80, listOf(67, 74, 79, 86), .61, 1.75, Voice.BELL)
            }
            "velvet_pulse" -> {
                for (start in listOf(.06, 1.22, 4.46, 5.62)) {
                    phrase(start, listOf(76, 83), .22, .72, Voice.WARM)
                    add(Note(start + .50, 80, .80, Voice.KEYS, .45))
                }
            }
            "signature_chime" -> {
                phrase(.05, listOf(79, 83, 86, 91, 86, 83), .32, 1.12, Voice.GLASS, 1.0)
                phrase(4.05, listOf(79, 86, 83, 91, 88, 86), .32, 1.12, Voice.BELL, 1.0)
            }
            "mint_drop" -> phrase(.05, listOf(88), .2, .80, Voice.GLASS)
            "glass_note" -> phrase(.05, listOf(79, 86), .22, .80, Voice.GLASS)
            "orbit_ping" -> phrase(.05, listOf(76, 80, 83), .20, .85, Voice.BELL)
            "soft_spark" -> phrase(.05, listOf(81, 85, 88), .16, .78, Voice.PLUCK)
            "twin_pearl" -> phrase(.05, listOf(74, 81), .32, .95, Voice.KEYS)
            else -> error("Unknown tone")
        }
    }
}
