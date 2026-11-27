package com.scaller.premium.telecom

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import android.telecom.PhoneAccountSuggestion
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import com.scaller.premium.data.CallerIdentity
import com.scaller.premium.data.ContactStore
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Process-local ownership of the Calls supplied by Telecom. UI and notification actions
 * address an unguessable call ID, never "the current call", so stale actions cannot
 * answer or disconnect a later caller. Every mutation is serialized on the main looper.
 */
object CallController {
    private val mutableState = MutableStateFlow(CallUiState())
    val state: StateFlow<CallUiState> = mutableState.asStateFlow()
    private val handler = Handler(Looper.getMainLooper())
    private var service: SCallInCallService? = null
    private var scope: CoroutineScope? = null
    private val entries = linkedMapOf<String, Entry>()
    private val shownIds = mutableSetOf<String>()

    private class Entry(val id: String, val call: Call, val callback: Call.Callback) {
        var lookupNumber: String? = null
        var identity: CallerIdentity? = null
        var everRinging = false
        var everActive = false
        var locallyDeclined = false
    }

    internal fun attach(boundService: SCallInCallService) {
        if (service === boundService) return
        service?.let(::detach)
        service = boundService
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        CallNotifications.ensureChannels(boundService)
        CallNotifications.clearStaleCallNotifications(boundService)
        mutableState.value = CallUiState()
    }

    internal fun detach(boundService: SCallInCallService) {
        if (service !== boundService) return
        entries.values.forEach {
            it.call.unregisterCallback(it.callback)
            CallNotifications.cancel(boundService, it.id)
        }
        entries.clear()
        shownIds.clear()
        scope?.cancel()
        scope = null
        service = null
        mutableState.value = CallUiState()
    }

    internal fun add(boundService: SCallInCallService, call: Call): String {
        attach(boundService)
        entries.values.firstOrNull { it.call === call }?.let { return it.id }
        val id = UUID.randomUUID().toString()
        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) = refresh(id)
            override fun onDetailsChanged(call: Call, details: Call.Details) = refresh(id)
            override fun onParentChanged(call: Call, parent: Call?) = refresh(id)
            override fun onChildrenChanged(call: Call, children: MutableList<Call>) = refresh(id)
        }
        entries[id] = Entry(id, call, callback)
        call.registerCallback(callback, handler)
        refresh(id)
        return id
    }

    internal fun remove(call: Call) {
        val entry = entries.values.firstOrNull { it.call === call } ?: return
        val boundService = service
        val snapshot = info(entry)
        entries.remove(entry.id)
        call.unregisterCallback(entry.callback)
        if (boundService != null) {
            CallNotifications.cancel(boundService, entry.id)
            val missed = call.details.disconnectCause?.code == DisconnectCause.MISSED
            if (entry.everRinging && !entry.everActive && !entry.locallyDeclined && missed) {
                CallNotifications.showMissed(boundService, snapshot)
            }
        }
        publish()
    }

    private fun refresh(id: String) {
        val entry = entries[id] ?: return
        when (status(entry.call)) {
            CallStatus.RINGING -> entry.everRinging = true
            CallStatus.ACTIVE -> entry.everActive = true
            else -> Unit
        }
        val number = number(entry.call)
        if (entry.lookupNumber != number) {
            entry.lookupNumber = number
            entry.identity = null
            val context = service?.applicationContext
            if (number.isNotBlank() && context != null) scope?.launch {
                val identity = ContactStore.lookup(context, number)
                // Late phonebook results from a removed call or changed handle are discarded.
                if (entries[id] === entry && entry.lookupNumber == number) {
                    entry.identity = identity
                    publish()
                }
            }
        }
        publish()
    }

    private fun publish() {
        val visible = entries.values.filter { it.call.parent == null }.map(::info)
        mutableState.value = mutableState.value.copy(calls = visible)
        service?.let { context ->
            val ids = visible.mapTo(mutableSetOf()) { it.id }
            (shownIds - ids).forEach { CallNotifications.cancel(context, it) }
            var notificationsAvailable = true
            visible.forEach { if (!CallNotifications.show(context, it)) notificationsAvailable = false }
            shownIds.clear()
            shownIds.addAll(ids)
            if (!notificationsAvailable) message("Call notification unavailable. Check notification settings or reopen S Caller.")
            context.updateProximity()
            context.updateIncomingFeatures(visible)
        }
        if (visible.isEmpty()) mutableState.value = CallUiState()
    }

    private fun info(entry: Entry): CallInfo {
        val details = entry.call.details
        val number = number(entry.call)
        val conference = details.hasProperty(Call.Details.PROPERTY_CONFERENCE)
        val networkName = if (details.callerDisplayNamePresentation == TelecomManager.PRESENTATION_ALLOWED)
            details.callerDisplayName?.takeIf(String::isNotBlank) else null
        val displayName = when {
            conference -> "Conference call"
            details.handlePresentation == TelecomManager.PRESENTATION_RESTRICTED -> "Private caller"
            else -> entry.identity?.name ?: networkName ?: number.ifBlank { "Unknown caller" }
        }
        val label = try {
            val context = service
            val account = details.accountHandle
            if (context != null && account != null) context.getSystemService(TelecomManager::class.java)
                ?.getPhoneAccount(account)?.label?.toString() else null
        } catch (_: SecurityException) { null }
        val selecting = isSelectingAccount(entry.call)
        return CallInfo(entry.id, displayName, number, entry.identity?.photoUri, status(entry.call),
            details.connectTimeMillis, details.can(Call.Details.CAPABILITY_HOLD), label,
            selecting, if (selecting) accountChoices(entry.call) else emptyList(),
            savedContactName = entry.identity?.name?.takeIf {
                !conference && number.isNotBlank() && entry.lookupNumber == number
            })
    }

    @Suppress("DEPRECATION")
    private fun isSelectingAccount(call: Call) = call.state == Call.STATE_SELECT_PHONE_ACCOUNT

    @Suppress("DEPRECATION")
    private fun accountChoices(call: Call): List<DialerAccount> {
        val context = service ?: return emptyList()
        fun read(bundle: Bundle?): List<PhoneAccountHandle> {
            if (bundle == null) return emptyList()
            if (Build.VERSION.SDK_INT >= 29) {
                val suggested = bundle.getParcelableArrayList<PhoneAccountSuggestion>(Call.EXTRA_SUGGESTED_PHONE_ACCOUNTS)
                if (!suggested.isNullOrEmpty()) return suggested.map { it.phoneAccountHandle }
            }
            return bundle.getParcelableArrayList<PhoneAccountHandle>(Call.AVAILABLE_PHONE_ACCOUNTS).orEmpty()
        }
        val handles = (read(call.details.extras) + read(call.details.intentExtras)).distinct()
        if (handles.isEmpty()) return DialerActions.availableAccounts(context)
        val telecom = context.getSystemService(TelecomManager::class.java)
        return handles.mapIndexed { index, handle ->
            val label = try { telecom?.getPhoneAccount(handle)?.label?.toString() } catch (_: SecurityException) { null }
            DialerAccount(handle, label?.takeIf(String::isNotBlank) ?: "SIM ${index + 1}")
        }
    }

    private fun number(call: Call): String =
        if (call.details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED)
            call.details.handle?.schemeSpecificPart.orEmpty() else ""

    @Suppress("DEPRECATION")
    private fun status(call: Call): CallStatus = when (call.state) {
        Call.STATE_RINGING, Call.STATE_SIMULATED_RINGING -> CallStatus.RINGING
        Call.STATE_DIALING -> CallStatus.DIALING
        Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT, Call.STATE_NEW -> CallStatus.CONNECTING
        Call.STATE_ACTIVE -> CallStatus.ACTIVE
        Call.STATE_HOLDING -> CallStatus.HOLDING
        Call.STATE_DISCONNECTING -> CallStatus.DISCONNECTING
        Call.STATE_DISCONNECTED -> CallStatus.DISCONNECTED
        else -> CallStatus.OTHER
    }

    fun answer(id: String) = onMain {
        val entry = entries[id] ?: return@onMain
        if (status(entry.call) == CallStatus.RINGING) safely {
            service?.prepareToFinishRinging(id)
            entry.call.answer(VideoProfile.STATE_AUDIO_ONLY)
        }
    }

    @Suppress("DEPRECATION")
    fun reject(id: String) = onMain {
        val entry = entries[id] ?: return@onMain
        if (status(entry.call) == CallStatus.RINGING) safely {
            service?.prepareToFinishRinging(id)
            entry.locallyDeclined = true
            entry.call.reject(false, null)
        }
    }

    fun disconnect(id: String) = onMain {
        val entry = entries[id] ?: return@onMain
        if (status(entry.call) != CallStatus.DISCONNECTED) safely {
            if (status(entry.call) == CallStatus.RINGING) service?.prepareToFinishRinging(id)
            entry.call.disconnect()
        }
    }

    fun selectPhoneAccount(id: String, handle: PhoneAccountHandle) = onMain {
        val entry = entries[id] ?: return@onMain
        if (!isSelectingAccount(entry.call)) return@onMain
        if (accountChoices(entry.call).none { it.handle == handle }) {
            message("That SIM is no longer available. Choose another SIM.")
            return@onMain
        }
        safely { entry.call.phoneAccountSelected(handle, false) }
    }

    fun setHeld(id: String, held: Boolean) = onMain {
        val entry = entries[id] ?: return@onMain
        if (!entry.call.details.can(Call.Details.CAPABILITY_HOLD)) {
            message("This call does not support Hold.")
            return@onMain
        }
        safely {
            if (held && status(entry.call) == CallStatus.ACTIVE) entry.call.hold()
            else if (!held && status(entry.call) == CallStatus.HOLDING) entry.call.unhold()
        }
    }

    fun setMuted(muted: Boolean) = onMain { safely { service?.setMuted(muted) } }

    fun setSpeaker(enabled: Boolean) = onMain { safely { service?.routeSpeaker(enabled) } }

    fun selectAudioOutput(id: String) = onMain { safely { service?.selectAudioOutput(id) } }

    fun playDtmf(id: String, digit: Char) = onMain {
        if (digit !in "0123456789*#") return@onMain
        entries[id]?.call?.let {
            if (status(it) == CallStatus.ACTIVE) safely {
                it.stopDtmfTone()
                it.playDtmfTone(digit)
            }
        }
    }

    fun stopDtmf(id: String) = onMain { entries[id]?.call?.let { safely { it.stopDtmfTone() } } }

    fun clearMessage() = onMain { mutableState.value = mutableState.value.copy(message = null) }

    internal fun message(message: String) {
        mutableState.value = mutableState.value.copy(message = message)
    }

    internal fun updateAudio(muted: Boolean? = null, speaker: Boolean? = null, canUseSpeaker: Boolean? = null) {
        val old = mutableState.value
        mutableState.value = old.copy(muted = muted ?: old.muted, speaker = speaker ?: old.speaker,
            canUseSpeaker = canUseSpeaker ?: old.canUseSpeaker)
    }

    internal fun updateAvailableAudioOutputs(outputs: List<AudioOutput>) {
        mutableState.value = mutableState.value.copy(availableAudioOutputs = outputs)
    }

    internal fun updateSelectedAudioOutput(id: String?) {
        mutableState.value = mutableState.value.copy(selectedAudioOutputId = id)
    }

    private fun safely(block: () -> Unit) {
        try { block() } catch (_: SecurityException) {
            message("Android did not allow that call action. Check the default Phone app setting.")
        } catch (_: IllegalStateException) {
            message("The call state changed. Please try again.")
        }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post { block() }
    }
}

