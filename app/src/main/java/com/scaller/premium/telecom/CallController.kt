package com.scaller.premium.telecom

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.Connection
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import android.telecom.PhoneAccountSuggestion
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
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
    private var platformCanAddCall = false
    private var pendingOperation: PendingOperation? = null
    private var operationTimeout: Runnable? = null
    private var operationToken = 0L

    private data class Placement(
        val context: Context,
        val number: String,
        val account: PhoneAccountHandle?,
        val onResult: (Result<Unit>) -> Unit,
    )

    private sealed class PendingOperation(val token: Long, val relatedIds: Set<String>, val timeoutMessage: String) {
        class AnswerAfterHold(token: Long, val activeId: String, val incomingId: String) :
            PendingOperation(token, setOf(activeId, incomingId), "The phone did not confirm Hold. Check the calls and try again.")
        class PlaceAfterHold(token: Long, val activeId: String, val placement: Placement) :
            PendingOperation(token, setOf(activeId), "The current call was not held. The additional call was not placed.")
        class Observe(
            token: Long,
            ids: Set<String>,
            timeoutMessage: String,
            val complete: (List<MultiCallFact>) -> Boolean,
            val valid: (List<MultiCallFact>) -> Boolean,
        ) : PendingOperation(token, ids, timeoutMessage)
    }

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
        platformCanAddCall = false
    }

    internal fun detach(boundService: SCallInCallService) {
        if (service !== boundService) return
        cancelOperation("The call session ended.", showMessage = false)
        entries.values.forEach {
            it.call.unregisterCallback(it.callback)
            CallNotifications.cancel(boundService, it.id)
        }
        entries.clear()
        shownIds.clear()
        scope?.cancel()
        scope = null
        service = null
        platformCanAddCall = false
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
            override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: MutableList<Call>) = refresh(id)
            override fun onCallDestroyed(call: Call) = remove(call)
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
        val facts = callFacts()
        advanceOperation(facts)
        // A child can arrive before its conference parent. Keep it visible until the
        // actual parent is known, so the in-call activity never briefly sees zero calls.
        val visibleIds = MultiCallPolicy.visibleCallIds(facts)
        val visible = entries.values.filter { it.id in visibleIds }.map { info(it, facts) }
        mutableState.value = mutableState.value.copy(calls = visible,
            operationInProgress = pendingOperation != null,
            canAddCall = pendingOperation == null && facts.any {
                !it.hasParent && it.state in setOf(CallStatus.ACTIVE, CallStatus.HOLDING)
            } && MultiCallPolicy.addCall(facts, platformCanAddCall) !is CallPreparation.Blocked)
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

    private fun entryFor(call: Call?): Entry? = if (call == null) null else entries.values.firstOrNull { it.call === call }

    private fun callFacts(): List<MultiCallFact> = entries.values.map { entry ->
        val call = entry.call
        val details = call.details
        MultiCallFact(
            id = entry.id, state = status(call),
            canHold = details.can(Call.Details.CAPABILITY_HOLD),
            supportsHold = details.can(Call.Details.CAPABILITY_SUPPORT_HOLD),
            source = details.accountHandle?.let { "${it.componentName.flattenToString()}:${it.userHandle}:${it.id}" },
            hasParent = call.parent != null, parentId = entryFor(call.parent)?.id,
            isConference = details.hasProperty(Call.Details.PROPERTY_CONFERENCE) || call.children.isNotEmpty(),
            childIds = call.children.mapNotNull { entryFor(it)?.id }.toSet(),
            conferenceableIds = call.conferenceableCalls.mapNotNull { entryFor(it)?.id }.toSet(),
            canMergeConference = details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE),
            canSwapConference = details.can(Call.Details.CAPABILITY_SWAP_CONFERENCE),
            canManageConference = details.can(Call.Details.CAPABILITY_MANAGE_CONFERENCE),
            canSeparate = details.can(Call.Details.CAPABILITY_SEPARATE_FROM_CONFERENCE),
            canDisconnect = details.can(Call.Details.CAPABILITY_DISCONNECT_FROM_CONFERENCE),
            activeChildId = if (Build.VERSION.SDK_INT >= 30) entryFor(call.genericConferenceActiveChildCall)?.id else null,
            answeringDropsForeground = details.extras?.getBoolean(Connection.EXTRA_ANSWERING_DROPS_FG_CALL) == true,
        )
    }

    private fun info(entry: Entry, facts: List<MultiCallFact> = callFacts(), includeChildren: Boolean = true): CallInfo {
        val details = entry.call.details
        val number = number(entry.call)
        val conference = details.hasProperty(Call.Details.PROPERTY_CONFERENCE) || entry.call.children.isNotEmpty()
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
        val answerPlan = MultiCallPolicy.answer(facts, entry.id)
        val participants = if (includeChildren) entry.call.children.mapNotNull { child ->
            val childEntry = entryFor(child)?.takeIf { it.call.parent === entry.call } ?: return@mapNotNull null
            val info = info(childEntry, facts, includeChildren = false)
            ConferenceParticipant(info.id, info.displayName, info.number, info.photoUri, info.state,
                canDisconnect = MultiCallPolicy.canManageParticipant(facts, entry.id, info.id, separate = false),
                canSeparate = MultiCallPolicy.canManageParticipant(facts, entry.id, info.id, separate = true))
        } else emptyList()
        return CallInfo(entry.id, displayName, number, entry.identity?.photoUri, status(entry.call),
            details.connectTimeMillis, details.can(Call.Details.CAPABILITY_HOLD), label,
            selecting, if (selecting) accountChoices(entry.call) else emptyList(),
            savedContactName = entry.identity?.name?.takeIf {
                !conference && number.isNotBlank() && entry.lookupNumber == number
            },
            isConference = conference, participants = participants,
            conferenceableCallIds = facts.filter {
                MultiCallPolicy.conferenceSource(facts, entry.id, it.id) != null
            }.map { it.id },
            canMergeConference = MultiCallPolicy.canOperateConference(facts, entry.id, merge = true),
            canSwapConference = MultiCallPolicy.canOperateConference(facts, entry.id, merge = false),
            canAnswer = answerPlan !is CallPreparation.Blocked && pendingOperation == null,
            answerRequiresHold = answerPlan is CallPreparation.HoldFirst,
            answerUnavailableReason = (answerPlan as? CallPreparation.Blocked)?.reason,
            swappableCallIds = facts.filter { MultiCallPolicy.canSwap(facts, entry.id, it.id) }.map { it.id })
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
        if (!entries.containsKey(id) || !operationAvailable()) return@onMain
        val facts = callFacts()
        when (val plan = MultiCallPolicy.answer(facts, id)) {
            is CallPreparation.Blocked -> message(plan.reason)
            CallPreparation.Ready -> answerNow(id)
            is CallPreparation.HoldFirst -> {
                if (MultiCallPolicy.canAnswerWithNativeHold(facts, id, plan.activeId)) {
                    // AOSP Telephony skips a standalone hold during call waiting. The exact
                    // incoming Call's Answer performs the same-account hold/answer sequence.
                    answerNow(id, plan.activeId, allowNativeHold = true)
                    return@onMain
                }
                val active = entries[plan.activeId] ?: return@onMain
                service?.prepareToFinishRinging(id)
                beginOperation(PendingOperation.AnswerAfterHold(++operationToken, plan.activeId, id))
                operationAction { active.call.hold() }
            }
        }
    }

    private fun answerNow(id: String, protectedCallId: String? = null, allowNativeHold: Boolean = false) {
        val entry = entries[id] ?: return
        val facts = callFacts()
        val canAnswer = MultiCallPolicy.answer(facts, id) == CallPreparation.Ready ||
            (allowNativeHold && protectedCallId != null &&
                MultiCallPolicy.canAnswerWithNativeHold(facts, id, protectedCallId))
        if (!canAnswer) {
            message("The calls changed before answering. Please try again.")
            return
        }
        service?.prepareToFinishRinging(id)
        observe(setOfNotNull(id, protectedCallId), "The phone has not confirmed that the call was answered.",
            complete = { facts -> MultiCallPolicy.answerObserved(facts, id, protectedCallId) },
            valid = { facts -> facts.any { it.id == id && !it.hasParent &&
                it.state in setOf(CallStatus.RINGING, CallStatus.CONNECTING, CallStatus.ACTIVE) } })
        operationAction { entry.call.answer(VideoProfile.STATE_AUDIO_ONLY) }
    }

    @Suppress("DEPRECATION")
    fun reject(id: String) = onMain {
        val entry = entries[id] ?: return@onMain
        if (status(entry.call) == CallStatus.RINGING) safely {
            cancelOperationFor(id)
            service?.prepareToFinishRinging(id)
            entry.locallyDeclined = true
            entry.call.reject(false, null)
        }
    }

    fun disconnect(id: String) = onMain {
        val entry = entries[id] ?: return@onMain
        // Conference members require their explicit parent + capability-gated action.
        if (entry.call.parent != null) return@onMain
        if (status(entry.call) != CallStatus.DISCONNECTED) safely {
            cancelOperationFor(id)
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
        if (!operationAvailable() || entry.call.parent != null) return@onMain
        val facts = callFacts()
        val fact = facts.first { it.id == id }
        if (!held && fact.state == CallStatus.HOLDING) {
            val active = facts.filter { !it.hasParent && it.state == CallStatus.ACTIVE }
            if (active.size == 1) {
                swapCalls(active.single().id, id)
                return@onMain
            }
            if (active.isNotEmpty() || facts.any { !it.hasParent &&
                    it.state in setOf(CallStatus.RINGING, CallStatus.DIALING, CallStatus.CONNECTING) }) {
                message("Another call is changing state. Please try again.")
                return@onMain
            }
        }
        // Resuming an exact active/held pair is a capability-checked native swap above.
        // A standalone Hold or Resume still requires the current HOLD capability.
        if (!fact.canHold) {
            message("This call does not support Hold.")
            return@onMain
        }
        val expected = if (held) CallStatus.HOLDING else CallStatus.ACTIVE
        val required = if (held) CallStatus.ACTIVE else CallStatus.HOLDING
        if (fact.state != required) return@onMain
        observe(setOf(id), "The carrier has not confirmed the Hold change.",
            complete = { current -> current.any { it.id == id && it.state == expected } },
            valid = { current -> current.any { it.id == id && !it.hasParent &&
                it.state in setOf(CallStatus.ACTIVE, CallStatus.HOLDING) } })
        operationAction { if (held) entry.call.hold() else entry.call.unhold() }
    }

    fun swapCalls(activeId: String, heldId: String) = onMain {
        if (!operationAvailable()) return@onMain
        if (!MultiCallPolicy.canSwap(callFacts(), activeId, heldId)) {
            message("These calls cannot be switched right now.")
            return@onMain
        }
        val target = entries[heldId] ?: return@onMain
        observe(setOf(activeId, heldId), "The carrier has not confirmed the call switch.",
            complete = { facts -> facts.any { it.id == heldId && it.state == CallStatus.ACTIVE } &&
                facts.any { it.id == activeId && it.state == CallStatus.HOLDING } },
            valid = { facts -> listOf(activeId, heldId).all { id -> facts.any {
                it.id == id && !it.hasParent && it.state in setOf(CallStatus.ACTIVE, CallStatus.HOLDING)
            } } })
        // AOSP Dialer resumes the chosen held Call for swapping. Telecom coordinates
        // the existing active call; issuing independent hold + unhold can double-swap.
        operationAction { target.call.unhold() }
    }

    fun mergeCalls(firstId: String, secondId: String) = onMain {
        if (!operationAvailable()) return@onMain
        val sourceId = MultiCallPolicy.conferenceSource(callFacts(), firstId, secondId)
        if (sourceId == null) {
            message("The carrier does not currently allow these calls to merge.")
            return@onMain
        }
        val otherId = if (sourceId == firstId) secondId else firstId
        val source = entries[sourceId] ?: return@onMain
        val other = entries[otherId] ?: return@onMain
        observe(setOf(firstId, secondId), "The carrier has not confirmed a conference. The calls remain separate unless shown as a conference.",
            complete = { facts ->
                val first = facts.firstOrNull { it.id == firstId }
                val second = facts.firstOrNull { it.id == secondId }
                first != null && second != null && ((first.parentId != null && first.parentId == second.parentId) ||
                    first.parentId == secondId || second.parentId == firstId)
            },
            valid = { facts -> listOf(firstId, secondId).all { id -> facts.any {
                it.id == id && it.state != CallStatus.DISCONNECTED && it.state != CallStatus.DISCONNECTING
            } } })
        operationAction { source.call.conference(other.call) }
    }

    fun mergeConference(id: String) = operateConference(id, merge = true)

    fun swapConference(id: String) = operateConference(id, merge = false)

    private fun operateConference(id: String, merge: Boolean) = onMain {
        if (!operationAvailable()) return@onMain
        val before = callFacts()
        if (!MultiCallPolicy.canOperateConference(before, id, merge)) {
            message("The carrier does not support that conference action right now.")
            return@onMain
        }
        val entry = entries[id] ?: return@onMain
        val original = before.first { it.id == id }
        val originalChildren = before.filter { it.id in original.childIds }.associate { it.id to it.state }
        observe(setOf(id), "The carrier has not confirmed the conference change.",
            complete = { facts ->
                val current = facts.firstOrNull { it.id == id }
                current != null && (if (merge) !current.canMergeConference || current.childIds != original.childIds
                else current.activeChildId != original.activeChildId ||
                    facts.filter { it.id in current.childIds }.associate { it.id to it.state } != originalChildren)
            },
            valid = { facts -> facts.any { it.id == id && it.isConference &&
                it.state in setOf(CallStatus.ACTIVE, CallStatus.HOLDING) } })
        operationAction { if (merge) entry.call.mergeConference() else entry.call.swapConference() }
    }

    fun separateParticipant(parentId: String, participantId: String) =
        participantAction(parentId, participantId, separate = true)

    fun disconnectParticipant(parentId: String, participantId: String) =
        participantAction(parentId, participantId, separate = false)

    private fun participantAction(parentId: String, participantId: String, separate: Boolean) = onMain {
        if (!operationAvailable()) return@onMain
        if (!MultiCallPolicy.canManageParticipant(callFacts(), parentId, participantId, separate)) {
            message("That participant is no longer available for this action.")
            return@onMain
        }
        val child = entries[participantId] ?: return@onMain
        observe(setOf(parentId, participantId), "The carrier has not confirmed the participant change.",
            complete = { facts ->
                val participant = facts.firstOrNull { it.id == participantId }
                if (separate) participant != null && !participant.hasParent
                else participant == null || participant.state == CallStatus.DISCONNECTED
            },
            valid = { facts -> facts.any { it.id == participantId && it.parentId == parentId } })
        operationAction { if (separate) child.call.splitFromConference() else child.call.disconnect() }
    }

    /** Keeps the normal permission and SIM chooser flow in MainActivity. */
    fun placeAdditionalCall(
        context: Context,
        number: String,
        accountHandle: PhoneAccountHandle? = null,
        onResult: (Result<Unit>) -> Unit,
    ) = onMain {
        val placement = Placement(context.applicationContext, number, accountHandle, onResult)
        val facts = callFacts()
        val hasOngoingCalls = facts.any { it.state != CallStatus.DISCONNECTED && it.state != CallStatus.DISCONNECTING }
        if (MultiCallPolicy.useNativePlacement(platformEmergencyNumber(context, number), hasOngoingCalls)) {
            // The platform owns emergency classification/routing. Cancel a pending
            // ordinary call so its late Hold callback cannot dial a second number.
            cancelOperation("A new call replaced the pending call action.", showMessage = false)
            onResult(DialerActions.placeCall(context, number, accountHandle))
            return@onMain
        }
        if (pendingOperation != null) {
            onResult(Result.failure(IllegalStateException("Wait for the current call action to finish.")))
            return@onMain
        }
        when (val plan = MultiCallPolicy.addCall(facts, freshCanAddCall())) {
            is CallPreparation.Blocked -> {
                message(plan.reason)
                onResult(Result.failure(IllegalStateException(plan.reason)))
            }
            CallPreparation.Ready -> placeAdditionalNow(placement)
            is CallPreparation.HoldFirst -> {
                val active = entries[plan.activeId] ?: run {
                    onResult(Result.failure(IllegalStateException("The current call changed. Please try again.")))
                    return@onMain
                }
                beginOperation(PendingOperation.PlaceAfterHold(++operationToken, plan.activeId, placement))
                operationAction { active.call.hold() }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun platformEmergencyNumber(context: Context, number: String): Boolean? = try {
        val dialString = PhoneNumberUtils.extractNetworkPortion(PhoneNumberUtils.stripSeparators(number.trim()))
        if (Build.VERSION.SDK_INT >= 29) context.getSystemService(TelephonyManager::class.java)?.isEmergencyNumber(dialString)
        else PhoneNumberUtils.isLocalEmergencyNumber(context, dialString)
    } catch (_: RuntimeException) {
        // Public API documents unavailable telephony / unsupported-device errors.
        // A local hold guard must never decide that an unknown number is non-emergency.
        null
    }

    private fun placeAdditionalNow(placement: Placement) {
        val before = callFacts()
        val live = before.any { it.state != CallStatus.DISCONNECTED && it.state != CallStatus.DISCONNECTING }
        if (live && MultiCallPolicy.addCall(before, freshCanAddCall()) != CallPreparation.Ready) {
            val reason = "The calls changed before dialing. Please try again."
            message(reason)
            placement.onResult(Result.failure(IllegalStateException(reason)))
            return
        }
        val knownIds = before.map { it.id }.toSet()
        observe(knownIds, "Android has not reported the additional call yet.",
            complete = { facts -> facts.any { it.id !in knownIds && !it.hasParent &&
                it.state in setOf(CallStatus.CONNECTING, CallStatus.DIALING, CallStatus.ACTIVE) } },
            valid = { facts -> facts.none { !it.hasParent && it.state == CallStatus.RINGING } })
        val result = DialerActions.placeCall(placement.context, placement.number, placement.account)
        if (result.isFailure) clearOperation()
        placement.onResult(result)
    }

    private fun freshCanAddCall(): Boolean = try {
        (service?.canAddCall() == true).also { platformCanAddCall = it }
    } catch (_: RuntimeException) { platformCanAddCall = false; false }

    internal fun updateCanAddCall(allowed: Boolean) {
        platformCanAddCall = allowed
        publish()
    }

    internal fun onServiceUnbound(boundService: SCallInCallService) {
        if (service !== boundService) return
        platformCanAddCall = false
        cancelOperation("The call session ended.", showMessage = false)
        mutableState.value = mutableState.value.copy(canAddCall = false)
    }

    private fun operationAvailable(): Boolean {
        if (pendingOperation == null) return true
        message("Wait for the current call action to finish.")
        return false
    }

    private fun observe(
        ids: Set<String>,
        timeoutMessage: String,
        complete: (List<MultiCallFact>) -> Boolean,
        valid: (List<MultiCallFact>) -> Boolean,
    ) = beginOperation(PendingOperation.Observe(++operationToken, ids, timeoutMessage, complete, valid))

    private fun beginOperation(operation: PendingOperation) {
        operationTimeout?.let(handler::removeCallbacks)
        pendingOperation = operation
        mutableState.value = mutableState.value.copy(operationInProgress = true, canAddCall = false)
        val timeout = Runnable {
            if (pendingOperation?.token != operation.token) return@Runnable
            advanceOperation(callFacts())
            if (pendingOperation?.token == operation.token) {
                cancelOperation(operation.timeoutMessage)
                publish()
            }
        }
        operationTimeout = timeout
        handler.postDelayed(timeout, 8_000)
    }

    private fun advanceOperation(facts: List<MultiCallFact>) {
        when (val operation = pendingOperation) {
            null -> Unit
            is PendingOperation.AnswerAfterHold -> when (MultiCallPolicy.holdProgress(facts,
                operation.activeId, operation.incomingId)) {
                HoldProgress.WAIT -> Unit
                HoldProgress.CANCEL -> cancelOperation("The calls changed before Hold and answer completed.")
                HoldProgress.ANSWERED -> clearOperation()
                HoldProgress.READY -> {
                    clearOperation()
                    answerNow(operation.incomingId, operation.activeId)
                }
            }
            is PendingOperation.PlaceAfterHold -> when (MultiCallPolicy.holdProgress(facts,
                operation.activeId, answerTargetId = null)) {
                HoldProgress.WAIT -> Unit
                HoldProgress.CANCEL, HoldProgress.ANSWERED ->
                    cancelOperation("The current call changed. The additional call was not placed.")
                HoldProgress.READY -> {
                    clearOperation()
                    placeAdditionalNow(operation.placement)
                }
            }
            is PendingOperation.Observe -> if (operation.complete(facts) || !operation.valid(facts)) clearOperation()
        }
    }

    private fun clearOperation() {
        operationTimeout?.let(handler::removeCallbacks)
        operationTimeout = null
        pendingOperation = null
        val facts = callFacts()
        mutableState.value = mutableState.value.copy(operationInProgress = false,
            canAddCall = facts.any { !it.hasParent && it.state in setOf(CallStatus.ACTIVE, CallStatus.HOLDING) } &&
                MultiCallPolicy.addCall(facts, platformCanAddCall) !is CallPreparation.Blocked)
    }

    private fun cancelOperation(reason: String, showMessage: Boolean = true) {
        val operation = pendingOperation ?: return
        clearOperation()
        if (showMessage) message(reason)
        if (operation is PendingOperation.PlaceAfterHold) {
            operation.placement.onResult(Result.failure(IllegalStateException(reason)))
        }
    }

    private fun cancelOperationFor(id: String) {
        if (id in pendingOperation?.relatedIds.orEmpty()) {
            cancelOperation("The pending action was canceled.", showMessage = false)
        }
    }

    private fun operationAction(action: () -> Unit) {
        if (!safely(action)) cancelOperation(mutableState.value.message ?: "The call action could not be completed.")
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

    private fun safely(block: () -> Unit): Boolean =
        try { block(); true } catch (_: SecurityException) {
            message("Android did not allow that call action. Check the default Phone app setting.")
            false
        } catch (_: IllegalStateException) {
            message("The call state changed. Please try again.")
            false
        } catch (_: IllegalArgumentException) {
            message("That call action is no longer available.")
            false
        }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post { block() }
    }
}

