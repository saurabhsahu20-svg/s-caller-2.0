package com.scaller.premium.setup

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.speech.tts.TextToSpeech

/** Availability checks only: no microphone, audio session, or SIM-call effects are opened. */
data class AudioCapabilities(
    val noiseSuppressorAvailable: Boolean,
    val acousticEchoCancelerAvailable: Boolean,
    val automaticGainControlAvailable: Boolean,
    val flipSensorAvailable: Boolean,
    val textToSpeechEngineAvailable: Boolean,
) {
    companion object {
        @Suppress("DEPRECATION")
        fun read(context: Context): AudioCapabilities {
            val sensors = context.getSystemService(SensorManager::class.java)
            return AudioCapabilities(
                noiseSuppressorAvailable = available { NoiseSuppressor.isAvailable() },
                acousticEchoCancelerAvailable = available { AcousticEchoCanceler.isAvailable() },
                automaticGainControlAvailable = available { AutomaticGainControl.isAvailable() },
                flipSensorAvailable = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY) != null ||
                    sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null,
                // Engine discovery cannot promise that an offline voice is installed.
                textToSpeechEngineAvailable = available {
                    context.packageManager.queryIntentServices(
                        Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0,
                    ).isNotEmpty()
                },
            )
        }

        private fun available(check: () -> Boolean): Boolean =
            try { check() } catch (_: RuntimeException) { false }
    }
}
