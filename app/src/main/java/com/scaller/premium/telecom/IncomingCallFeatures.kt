package com.scaller.premium.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.scaller.premium.data.AppPreferences
import java.util.Locale

/** Optional effects are scoped to live ringing calls. Telecom continues to own the ringtone. */
internal class IncomingCallFeatures(private val context: Context) : SensorEventListener, AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private val preferences = AppPreferences(context)
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val flip = FlipToSilencePolicy()
    private val speech = SavedNameAnnouncementPolicy()
    private var calls: List<CallInfo> = emptyList()
    private var active = true
    private var closed = false
    private var sensorRegistered = false
    private var receiverRegistered = false
    private var tts: TextToSpeech? = null
    private var pending: SavedNameAnnouncement? = null
    private var generation = 0L
    private var delayedSpeech: Runnable? = null
    private var focusRequest: AudioFocusRequest? = null
    private val speechAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val environmentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refresh()
    }
    private val preferenceObserver = preferences.observe {
        if (Looper.myLooper() == Looper.getMainLooper()) refresh() else main.post { refresh() }
    }

    fun update(newCalls: List<CallInfo>) {
        calls = newCalls
        refresh()
    }

    fun resume() {
        if (closed || active) return
        active = true
        calls = emptyList()
        refresh()
    }

    fun pause() {
        active = false
        flip.pause()
        unregisterSensor()
        unregisterEnvironmentReceiver()
        stopSpeech()
    }

    /** Includes a system silence request and the flip gesture; neither rejects the call. */
    fun onRingerSilenced() {
        val ringingIds = calls.filter { it.state == CallStatus.RINGING }.map { it.id }
        flip.silence(ringingIds)
        speech.silence(ringingIds)
        unregisterSensor()
        stopSpeech()
    }

    /** Stop before a user action crosses the asynchronous Telecom state boundary. */
    fun onCallAction(id: String) {
        speech.silence(listOf(id))
        flip.silence(listOf(id))
        if (pending?.callId == id) stopSpeech()
        updateSensor()
    }

    private fun refresh() {
        if (closed || !active) return
        flip.update(calls, preferences.flipToSilence)
        updateSensor()
        speech.reconcile(calls)
        val wantsSpeech = preferences.announceSavedName && calls.any { it.state == CallStatus.RINGING }
        updateEnvironmentReceiver(wantsSpeech)
        val allowed = speechEnvironmentAllows()
        pending?.let {
            if (!speech.mayContinue(it, calls, wantsSpeech, allowed)) stopSpeech()
        }
        if (!wantsSpeech) {
            stopSpeech()
            return
        }
        if (pending == null) speech.next(calls, wantsSpeech, allowed)?.let(::startSpeech)
    }

    private fun updateSensor() {
        if (!flip.needsSensor) {
            unregisterSensor()
            return
        }
        if (sensorRegistered) return
        val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sensorRegistered = try {
            sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI, main) == true
        } catch (_: RuntimeException) { false }
    }

    private fun unregisterSensor() {
        if (!sensorRegistered) return
        sensorManager?.unregisterListener(this)
        sensorRegistered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!active || closed || !sensorRegistered || !preferences.flipToSilence || event.values.size < 3) return
        val id = flip.sample(event.timestamp / 1_000_000, event.values[0], event.values[1], event.values[2]) ?: return
        if (calls.none { it.id == id && it.state == CallStatus.RINGING }) return
        // Cancel both pending and playing speech before asking Telecom to silence ringing.
        onRingerSilenced()
        try {
            silenceAsDefaultDialer()
        } catch (_: SecurityException) {
            CallController.message("Flip to silence needs S Caller to be the default Phone app.")
        } catch (_: RuntimeException) {
            CallController.message("The ringtone could not be silenced. Use the phone's volume button.")
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    // The public TelecomManager contract permits the default dialer as an alternative
    // to privileged MODIFY_PHONE_STATE. The SDK permission annotation cannot express
    // that role check. Keep the live role guard here; the caller handles a role-loss race.
    // https://developer.android.com/reference/android/telecom/TelecomManager#silenceRinger()
    @SuppressLint("MissingPermission")
    private fun silenceAsDefaultDialer() {
        val telecom = context.getSystemService(TelecomManager::class.java) ?: return
        if (telecom.defaultDialerPackage != context.packageName) throw SecurityException("Default Phone role required")
        telecom.silenceRinger()
    }

    private fun speechEnvironmentAllows(): Boolean = try {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED &&
            audioManager?.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            ((audioManager?.getStreamVolume(AudioManager.STREAM_RING) ?: 0) > 0) &&
            notifications?.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
    } catch (_: RuntimeException) { false }

    private fun updateEnvironmentReceiver(needed: Boolean) {
        if (!needed) {
            unregisterEnvironmentReceiver()
            return
        }
        if (receiverRegistered) return
        val filter = IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION).apply {
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        }
        try {
            ContextCompat.registerReceiver(context, environmentReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
        } catch (_: RuntimeException) { /* The pre-speech checks still fail closed. */ }
    }

    private fun unregisterEnvironmentReceiver() {
        if (!receiverRegistered) return
        try { context.unregisterReceiver(environmentReceiver) } catch (_: IllegalArgumentException) { }
        receiverRegistered = false
    }

    private fun startSpeech(announcement: SavedNameAnnouncement) {
        pending = announcement
        val token = ++generation
        // Let the call notification/activity settle before checking audio-focus eligibility.
        val task = Runnable {
            delayedSpeech = null
            if (!canSpeak(token)) { stopSpeech(); return@Runnable }
            try {
                tts = TextToSpeech(context.applicationContext) { status ->
                    main.post {
                        if (token != generation) return@post
                        if (status != TextToSpeech.SUCCESS || !canSpeak(token)) stopSpeech()
                        else onSpeechReady(token)
                    }
                }
            } catch (_: RuntimeException) { stopSpeech() }
        }
        delayedSpeech = task
        main.postDelayed(task, 500)
    }

    private fun canSpeak(token: Long): Boolean {
        val announcement = pending ?: return false
        return token == generation && !closed && active && speech.mayContinue(
            announcement, calls, preferences.announceSavedName, speechEnvironmentAllows(),
        )
    }

    private fun onSpeechReady(token: Long) {
        val engine = tts ?: return
        try {
            val voice = offlineVoice(engine) ?: run { stopSpeech(); return }
            if (engine.setVoice(voice) != TextToSpeech.SUCCESS ||
                engine.voice?.isNetworkConnectionRequired != false ||
                engine.setAudioAttributes(speechAttributes) != TextToSpeech.SUCCESS) {
                stopSpeech()
                return
            }
            if (!canSpeak(token)) { stopSpeech(); return }
            val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(speechAttributes)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener({ change ->
                    if (change < 0 && token == generation) stopSpeech()
                }, main)
                .build()
            focusRequest = focus
            // On Android 15+ a background app may be denied focus. Do not create a
            // foreground service or play anyway to bypass that platform decision.
            if (audioManager?.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED || !canSpeak(token)) {
                stopSpeech()
                return
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) = finish()
                @Deprecated("Platform compatibility callback")
                override fun onError(utteranceId: String?) = finish()
                override fun onError(utteranceId: String?, errorCode: Int) = finish()
                override fun onStop(utteranceId: String?, interrupted: Boolean) = finish()
                private fun finish() { main.post { if (token == generation) stopSpeech() } }
            })
            val name = pending?.savedName ?: run { stopSpeech(); return }
            if (engine.speak("Incoming call from $name", TextToSpeech.QUEUE_FLUSH, null,
                    "saved-caller-$token") == TextToSpeech.ERROR) stopSpeech()
        } catch (_: RuntimeException) { stopSpeech() }
    }

    private fun offlineVoice(engine: TextToSpeech): Voice? {
        val locale = Locale.getDefault()
        fun installedOffline(voice: Voice) = !voice.isNetworkConnectionRequired &&
            voice.locale.language == locale.language &&
            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty()
        return engine.voice?.takeIf(::installedOffline)
            ?: engine.voices.orEmpty().filter(::installedOffline)
                .sortedWith(compareByDescending<Voice> { it.locale.country == locale.country }
                    .thenByDescending { it.quality }.thenBy { it.name })
                .firstOrNull()
    }

    private fun stopSpeech() {
        generation++
        delayedSpeech?.let(main::removeCallbacks)
        delayedSpeech = null
        pending = null
        val engine = tts
        tts = null
        try { engine?.stop() } catch (_: RuntimeException) { }
        try { engine?.shutdown() } catch (_: RuntimeException) { }
        focusRequest?.let { request ->
            try { audioManager?.abandonAudioFocusRequest(request) } catch (_: RuntimeException) { }
        }
        focusRequest = null
    }

    override fun close() {
        if (closed) return
        closed = true
        preferenceObserver.close()
        pause()
        calls = emptyList()
    }
}
