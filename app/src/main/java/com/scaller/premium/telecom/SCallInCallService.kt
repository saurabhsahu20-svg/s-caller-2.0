package com.scaller.premium.telecom

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.OutcomeReceiver
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import android.telecom.TelecomManager
import androidx.annotation.RequiresApi

/** A genuine system-bound PSTN InCallService; the platform owns the call connection. */
class SCallInCallService : InCallService() {
    private var endpoints: List<CallEndpoint> = emptyList()
    private var lastNonSpeakerId: String? = null
    private var selectedOutput: AudioOutputType? = null
    private var modernEndpointReceived = false
    private var proximityLock: PowerManager.WakeLock? = null
    private var nearEarSensor: NearEarSensor? = null
    private var incomingFeatures: IncomingCallFeatures? = null
    private val incomingUiHandler = Handler(Looper.getMainLooper())
    private val incomingPresentationGate = IncomingPresentationGate()
    private val pendingIncomingUi = mutableMapOf<String, Runnable>()

    override fun onCreate() {
        super.onCreate()
        nearEarSensor = NearEarSensor(this)
        incomingFeatures = IncomingCallFeatures(this)
        CallController.attach(this)
    }

    override fun onBind(intent: Intent): IBinder? {
        incomingFeatures?.resume()
        return super.onBind(intent)
    }

    override fun onUnbind(intent: Intent): Boolean {
        CallController.onServiceUnbound(this)
        incomingFeatures?.pause()
        cancelIncomingPresentations()
        nearEarSensor?.setEnabled(false)
        releaseProximity(waitForFar = false)
        selectedOutput = null
        modernEndpointReceived = false
        return super.onUnbind(intent)
    }

    @Suppress("DEPRECATION")
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        val id = CallController.add(this, call)
        CallController.updateCanAddCall(canAddCall())
        // Incoming calls use the notification/FSI path. Outgoing calls are initiated by
        // the user; Telecom's bound InCallService is permitted to show their call UI.
        if (call.state == Call.STATE_DIALING || call.state == Call.STATE_CONNECTING ||
            call.state == Call.STATE_SELECT_PHONE_ACCOUNT) showCall(id)
    }

    override fun onCallRemoved(call: Call) {
        CallController.remove(call)
        super.onCallRemoved(call)
        CallController.updateCanAddCall(canAddCall())
    }

    override fun onCanAddCallChanged(canAddCall: Boolean) {
        super.onCanAddCallChanged(canAddCall)
        CallController.updateCanAddCall(canAddCall)
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        showCall(CallController.state.value.calls.primaryCall()?.id, showDialpad)
    }

    override fun onSilenceRinger() {
        super.onSilenceRinger()
        incomingFeatures?.onRingerSilenced()
    }

    internal fun updateIncomingFeatures(calls: List<CallInfo>) {
        incomingFeatures?.update(calls)
        updateIncomingPresentation(calls)
    }

    internal fun prepareToFinishRinging(id: String) {
        incomingFeatures?.onCallAction(id)
    }

    @Deprecated("Platform legacy callback; retained for Android 8–13")
    @Suppress("DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        // Some OEMs deliver this initial route before the API34 endpoint callback.
        // Keep it as a fallback until an actual modern endpoint is observed.
        if (!modernEndpointReceived) {
            updateLegacyAudio(audioState)
            updateProximity()
        }
    }

    @RequiresApi(34)
    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        super.onCallEndpointChanged(callEndpoint)
        updateEndpoint(callEndpoint)
        updateProximity()
    }

    @RequiresApi(34)
    private fun updateEndpoint(callEndpoint: CallEndpoint) {
        modernEndpointReceived = true
        val speaker = callEndpoint.endpointType == CallEndpoint.TYPE_SPEAKER
        if (!speaker) lastNonSpeakerId = callEndpoint.identifier.toString()
        CallController.updateAudio(speaker = speaker)
        CallController.updateSelectedAudioOutput(callEndpoint.identifier.toString())
        selectedOutput = endpointOutput(callEndpoint).type
    }

    @Suppress("DEPRECATION")
    private fun updateLegacyAudio(audioState: CallAudioState) {
        CallController.updateAudio(
            muted = audioState.isMuted,
            speaker = audioState.route == CallAudioState.ROUTE_SPEAKER,
            canUseSpeaker = audioState.supportedRouteMask and CallAudioState.ROUTE_SPEAKER != 0,
        )
        CallController.updateAvailableAudioOutputs(legacyOutputs(audioState.supportedRouteMask))
        CallController.updateSelectedAudioOutput(legacyId(audioState.route))
        selectedOutput = when (audioState.route) {
            CallAudioState.ROUTE_EARPIECE -> AudioOutputType.EARPIECE
            CallAudioState.ROUTE_SPEAKER -> AudioOutputType.SPEAKER
            CallAudioState.ROUTE_WIRED_HEADSET -> AudioOutputType.WIRED_HEADSET
            CallAudioState.ROUTE_BLUETOOTH -> AudioOutputType.BLUETOOTH
            else -> AudioOutputType.OTHER
        }
    }

    @Suppress("DEPRECATION")
    private fun initializeAudioRoute() {
        // A cached route can already exist when the first call is delivered.
        if (modernEndpointReceived || (Build.VERSION.SDK_INT < 34 && selectedOutput != null)) return
        try {
            if (Build.VERSION.SDK_INT >= 34) currentCallEndpoint?.let(::updateEndpoint)
            if (selectedOutput == null) callAudioState?.let(::updateLegacyAudio)
        } catch (_: RuntimeException) { /* A later real route callback will retry protection. */ }
    }

    @RequiresApi(34)
    override fun onAvailableCallEndpointsChanged(availableEndpoints: MutableList<CallEndpoint>) {
        super.onAvailableCallEndpointsChanged(availableEndpoints)
        endpoints = availableEndpoints.toList()
        CallController.updateAudio(canUseSpeaker = endpoints.any { it.endpointType == CallEndpoint.TYPE_SPEAKER })
        CallController.updateAvailableAudioOutputs(endpoints.map(::endpointOutput))
    }

    @RequiresApi(34)
    override fun onMuteStateChanged(isMuted: Boolean) {
        super.onMuteStateChanged(isMuted)
        CallController.updateAudio(muted = isMuted)
    }

    @Suppress("DEPRECATION")
    internal fun routeSpeaker(enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= 34) routeEndpoint(enabled)
        else {
            val available = callAudioState?.supportedRouteMask ?: 0
            val route = if (enabled) CallAudioState.ROUTE_SPEAKER
                else when {
                    available and CallAudioState.ROUTE_WIRED_HEADSET != 0 -> CallAudioState.ROUTE_WIRED_HEADSET
                    available and CallAudioState.ROUTE_BLUETOOTH != 0 -> CallAudioState.ROUTE_BLUETOOTH
                    else -> CallAudioState.ROUTE_EARPIECE
                }
            if (available and route != 0) setAudioRoute(route)
            else CallController.message("That audio output is no longer available.")
        }
    }

    @Suppress("DEPRECATION")
    internal fun selectAudioOutput(id: String) {
        if (Build.VERSION.SDK_INT >= 34) {
            val endpoint = endpoints.firstOrNull { it.identifier.toString() == id }
            if (endpoint == null) CallController.message("That audio output is no longer available.")
            else requestEndpoint(endpoint)
        } else {
            val available = callAudioState?.supportedRouteMask ?: 0
            val route = legacyRoutes.firstOrNull { legacyId(it) == id && available and it != 0 }
            if (route == null) CallController.message("That audio output is no longer available.")
            else setAudioRoute(route)
        }
    }

    @RequiresApi(34)
    private fun routeEndpoint(speaker: Boolean) {
        val endpoint = if (speaker) endpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_SPEAKER }
        else endpoints.firstOrNull { it.identifier.toString() == lastNonSpeakerId && it.endpointType != CallEndpoint.TYPE_SPEAKER }
            ?: endpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_WIRED_HEADSET }
            ?: endpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_EARPIECE }
            ?: endpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
        if (endpoint == null) {
            CallController.message("That audio route is not available yet. Please try again.")
            return
        }
        requestEndpoint(endpoint)
    }

    @RequiresApi(34)
    private fun requestEndpoint(endpoint: CallEndpoint) {
        requestCallEndpointChange(endpoint, mainExecutor, object : OutcomeReceiver<Void, CallEndpointException> {
            override fun onResult(result: Void?) = Unit
            override fun onError(error: CallEndpointException) {
                CallController.message("Audio could not switch. Check the connected device and try again.")
            }
        })
        // UI reflects onCallEndpointChanged, never an optimistic route guess.
    }

    @RequiresApi(34)
    private fun endpointOutput(endpoint: CallEndpoint): AudioOutput {
        val type = when (endpoint.endpointType) {
            CallEndpoint.TYPE_EARPIECE -> AudioOutputType.EARPIECE
            CallEndpoint.TYPE_SPEAKER -> AudioOutputType.SPEAKER
            CallEndpoint.TYPE_WIRED_HEADSET -> AudioOutputType.WIRED_HEADSET
            CallEndpoint.TYPE_BLUETOOTH -> AudioOutputType.BLUETOOTH
            else -> AudioOutputType.OTHER
        }
        return AudioOutput(endpoint.identifier.toString(),
            endpoint.endpointName.toString().takeIf { it.isNotBlank() } ?: routeLabel(type), type)
    }

    @Suppress("DEPRECATION")
    private fun legacyOutputs(mask: Int): List<AudioOutput> = legacyRoutes.filter { mask and it != 0 }.map { route ->
        val type = when (route) {
            CallAudioState.ROUTE_EARPIECE -> AudioOutputType.EARPIECE
            CallAudioState.ROUTE_SPEAKER -> AudioOutputType.SPEAKER
            CallAudioState.ROUTE_WIRED_HEADSET -> AudioOutputType.WIRED_HEADSET
            else -> AudioOutputType.BLUETOOTH
        }
        AudioOutput(legacyId(route)!!, routeLabel(type), type)
    }

    @Suppress("DEPRECATION")
    private fun legacyId(route: Int): String? = when (route) {
        CallAudioState.ROUTE_EARPIECE -> "legacy:earpiece"
        CallAudioState.ROUTE_SPEAKER -> "legacy:speaker"
        CallAudioState.ROUTE_WIRED_HEADSET -> "legacy:wired"
        CallAudioState.ROUTE_BLUETOOTH -> "legacy:bluetooth"
        else -> null
    }

    private fun routeLabel(type: AudioOutputType) = when (type) {
        AudioOutputType.EARPIECE -> "Phone earpiece"
        AudioOutputType.SPEAKER -> "Speaker"
        AudioOutputType.WIRED_HEADSET -> "Wired headset"
        AudioOutputType.BLUETOOTH -> "Bluetooth"
        AudioOutputType.OTHER -> "Call audio"
    }

    private fun showCall(id: String?, showDialpad: Boolean = false) {
        if (CallController.state.value.calls.isEmpty()) return
        try { startActivity(CallNotifications.callIntent(this, id, showDialpad)) }
        catch (_: SecurityException) { /* The ongoing notification remains available. */ }
        catch (_: IllegalStateException) { /* Do not loop background activity launches. */ }
    }

    private fun updateIncomingPresentation(calls: List<CallInfo>) {
        val ringing = calls.filter { it.state == CallStatus.RINGING }.mapTo(mutableSetOf()) { it.id }
        (pendingIncomingUi.keys - ringing).forEach { id ->
            pendingIncomingUi.remove(id)?.let(incomingUiHandler::removeCallbacks)
        }
        incomingPresentationGate.newRingingIds(calls).forEach { id ->
            if (!canSupplementIncomingPresentation()) return@forEach
            // FSI remains the normal entry point. One delayed Telecom-bound attempt
            // covers OEM notification presentation delays without a retry/launch loop.
            val action = Runnable {
                pendingIncomingUi.remove(id)
                if (CallController.state.value.calls.any { it.id == id && it.state == CallStatus.RINGING } &&
                    canSupplementIncomingPresentation()) showCall(id)
            }
            pendingIncomingUi[id] = action
            incomingUiHandler.postDelayed(action, 750L)
        }
    }

    private fun canSupplementIncomingPresentation(): Boolean = try {
        val manager = getSystemService(NotificationManager::class.java)
        val power = getSystemService(PowerManager::class.java)
        val keyguard = getSystemService(KeyguardManager::class.java)
        allowLockedIncomingPresentation(
            defaultPhone = getSystemService(TelecomManager::class.java)?.defaultDialerPackage == packageName,
            notificationsAllowed = manager?.areNotificationsEnabled() == true,
            highImportance = (manager?.getNotificationChannel(CallNotifications.INCOMING_CHANNEL_ID)?.importance ?: 0) >= NotificationManager.IMPORTANCE_HIGH,
            fullScreenAllowed = Build.VERSION.SDK_INT < 34 || manager?.canUseFullScreenIntent() == true,
            // Let the platform notification path alone apply DND/contact exceptions.
            interruptionsAllowed = manager?.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL,
            lockedOrScreenOff = keyguard?.isKeyguardLocked == true || power?.isInteractive == false,
            alreadyVisible = CallScreenPresence.isVisible(),
        )
    } catch (_: RuntimeException) { false }

    private fun cancelIncomingPresentations() {
        pendingIncomingUi.values.forEach(incomingUiHandler::removeCallbacks)
        pendingIncomingUi.clear()
        incomingPresentationGate.clear()
    }

    /** Only actual earpiece audio may blank the screen near the user's ear. */
    @SuppressLint("WakelockTimeout")
    internal fun updateProximity() {
        initializeAudioRoute()
        val calls = CallController.state.value.calls
        val needed = needsNearEarProtection(calls, selectedOutput)
        nearEarSensor?.setEnabled(needed)
        try {
            if (needed) {
                val power = getSystemService(PowerManager::class.java) ?: return
                if (!power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
                val lock = proximityLock ?: power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                    "SCaller:InCallProximity").also { it.setReferenceCounted(false); proximityLock = it }
                // This lock does not keep the CPU awake; call state and real audio-route
                // callbacks release it on Hold, route switch, disconnect, or service teardown.
                if (!lock.isHeld) lock.acquire()
            } else releaseProximity(waitForFar = calls.any { it.state == CallStatus.HOLDING } && selectedOutput == AudioOutputType.EARPIECE)
        } catch (_: SecurityException) { /* Basic calling remains available if an OEM denies proximity control. */ }
    }

    private fun releaseProximity(waitForFar: Boolean = true) {
        proximityLock?.let { if (it.isHeld) it.release(
            if (waitForFar) PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY else 0,
        ) }
    }

    override fun onDestroy() {
        cancelIncomingPresentations()
        incomingFeatures?.close()
        incomingFeatures = null
        nearEarSensor?.close()
        nearEarSensor = null
        releaseProximity(waitForFar = false)
        proximityLock = null
        selectedOutput = null
        modernEndpointReceived = false
        CallController.detach(this)
        endpoints = emptyList()
        super.onDestroy()
    }

    private companion object {
        @Suppress("DEPRECATION")
        val legacyRoutes = listOf(CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_SPEAKER,
            CallAudioState.ROUTE_WIRED_HEADSET, CallAudioState.ROUTE_BLUETOOTH)
    }
}
