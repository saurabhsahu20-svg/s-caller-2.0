package com.scaller.premium.telecom

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.OutcomeReceiver
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import androidx.annotation.RequiresApi

/** A genuine system-bound PSTN InCallService; the platform owns the call connection. */
class SCallInCallService : InCallService() {
    private var endpoints: List<CallEndpoint> = emptyList()
    private var lastNonSpeakerId: String? = null
    private var audioIsEarpiece = false
    private var proximityLock: PowerManager.WakeLock? = null
    private var incomingFeatures: IncomingCallFeatures? = null

    override fun onCreate() {
        super.onCreate()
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
        releaseProximity()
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
    }

    internal fun prepareToFinishRinging(id: String) {
        incomingFeatures?.onCallAction(id)
    }

    @Deprecated("Platform legacy callback; retained for Android 8–13")
    @Suppress("DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        if (Build.VERSION.SDK_INT < 34) {
            CallController.updateAudio(
                muted = audioState.isMuted,
                speaker = audioState.route == CallAudioState.ROUTE_SPEAKER,
                canUseSpeaker = audioState.supportedRouteMask and CallAudioState.ROUTE_SPEAKER != 0,
            )
            CallController.updateAvailableAudioOutputs(legacyOutputs(audioState.supportedRouteMask))
            CallController.updateSelectedAudioOutput(legacyId(audioState.route))
            audioIsEarpiece = audioState.route == CallAudioState.ROUTE_EARPIECE
            updateProximity()
        }
    }

    @RequiresApi(34)
    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        super.onCallEndpointChanged(callEndpoint)
        val speaker = callEndpoint.endpointType == CallEndpoint.TYPE_SPEAKER
        if (!speaker) lastNonSpeakerId = callEndpoint.identifier.toString()
        CallController.updateAudio(speaker = speaker)
        CallController.updateSelectedAudioOutput(callEndpoint.identifier.toString())
        audioIsEarpiece = callEndpoint.endpointType == CallEndpoint.TYPE_EARPIECE
        updateProximity()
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

    /** Only actual earpiece audio may blank the screen near the user's ear. */
    @SuppressLint("WakelockTimeout")
    internal fun updateProximity() {
        val needed = audioIsEarpiece && CallController.state.value.calls.any { it.state == CallStatus.ACTIVE }
        try {
            if (needed) {
                val power = getSystemService(PowerManager::class.java) ?: return
                if (!power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
                val lock = proximityLock ?: power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                    "SCaller:InCallProximity").also { it.setReferenceCounted(false); proximityLock = it }
                // This lock does not keep the CPU awake; call state and real audio-route
                // callbacks release it on Hold, route switch, disconnect, or service teardown.
                if (!lock.isHeld) lock.acquire()
            } else releaseProximity(waitForFar = audioIsEarpiece)
        } catch (_: SecurityException) { /* Basic calling remains available if an OEM denies proximity control. */ }
    }

    private fun releaseProximity(waitForFar: Boolean = true) {
        proximityLock?.let { if (it.isHeld) it.release(
            if (waitForFar) PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY else 0,
        ) }
    }

    override fun onDestroy() {
        incomingFeatures?.close()
        incomingFeatures = null
        releaseProximity()
        proximityLock = null
        audioIsEarpiece = false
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
