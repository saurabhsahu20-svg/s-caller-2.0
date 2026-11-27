package com.scaller.premium.telecom

/** A snapshot of observed Telecom facts; no Android objects or predicted call states. */
internal data class MultiCallFact(
    val id: String,
    val state: CallStatus,
    val canHold: Boolean = false,
    val supportsHold: Boolean = false,
    val source: String? = null,
    val hasParent: Boolean = false,
    val parentId: String? = null,
    val isConference: Boolean = false,
    val childIds: Set<String> = emptySet(),
    val conferenceableIds: Set<String> = emptySet(),
    val canMergeConference: Boolean = false,
    val canSwapConference: Boolean = false,
    val canManageConference: Boolean = false,
    val canSeparate: Boolean = false,
    val canDisconnect: Boolean = false,
    val activeChildId: String? = null,
    val answeringDropsForeground: Boolean = false,
)

internal sealed interface CallPreparation {
    data object Ready : CallPreparation
    data class HoldFirst(val activeId: String) : CallPreparation
    data class Blocked(val reason: String) : CallPreparation
}

internal enum class HoldProgress { WAIT, READY, ANSWERED, CANCEL }

internal object MultiCallPolicy {
    private val conversationStates = setOf(CallStatus.ACTIVE, CallStatus.HOLDING)
    private val endedStates = setOf(CallStatus.DISCONNECTING, CallStatus.DISCONNECTED)

    /** Unknown emergency classification must be left to native Telecom as well. */
    fun useNativePlacement(platformEmergency: Boolean?, hasOngoingCalls: Boolean): Boolean =
        !hasOngoingCalls || platformEmergency != false

    fun visibleCallIds(calls: List<MultiCallFact>): Set<String> {
        val knownIds = calls.map { it.id }.toSet()
        return calls.filter { !it.hasParent || it.parentId !in knownIds }.map { it.id }.toSet()
    }

    fun answer(calls: List<MultiCallFact>, targetId: String): CallPreparation {
        val target = calls.singleOrNull { it.id == targetId } ?: return blocked("This incoming call has ended.")
        if (target.hasParent || target.state != CallStatus.RINGING) return blocked("This call is no longer ringing.")
        if (unresolvedConference(calls)) return blocked("Call details are updating. Please try again.")
        val others = calls.filter { !it.hasParent && it.id != targetId && it.state !in endedStates }
        if (others.any { it.state !in conversationStates && it.state != CallStatus.RINGING }) {
            return blocked("Wait for the other call to finish connecting.")
        }
        val active = others.filter { it.state == CallStatus.ACTIVE }
        if (active.size > 1) return blocked("The phone cannot safely hold all current calls.")
        val current = active.singleOrNull() ?: return CallPreparation.Ready
        if (target.answeringDropsForeground) {
            return blocked("Your phone reports that answering would end the current call. End it yourself before answering.")
        }
        // Telephony removes standalone HOLD when a second top-level call arrives.
        // SUPPORT_HOLD is sufficient only for the exact same-account native pair below;
        // other arrangements still require current HOLD to avoid a disconnect fallback.
        if (!current.canHold && !canAnswerWithNativeHold(calls, targetId, current.id)) {
            return blocked("The current call cannot be held. End it yourself before answering.")
        }
        return CallPreparation.HoldFirst(current.id)
    }

    /** Telephony can intentionally defer a same-account waiting-call hold until Answer. */
    fun canAnswerWithNativeHold(calls: List<MultiCallFact>, incomingId: String, activeId: String): Boolean {
        if (incomingId == activeId || unresolvedConference(calls)) return false
        val live = calls.filter { !it.hasParent && it.state !in endedStates }
        if (live.size != 2) return false
        val active = live.singleOrNull { it.id == activeId } ?: return false
        val incoming = live.singleOrNull { it.id == incomingId } ?: return false
        return active.state == CallStatus.ACTIVE && incoming.state == CallStatus.RINGING &&
            !incoming.answeringDropsForeground && (active.canHold || active.supportsHold) &&
            active.source != null && active.source == incoming.source
    }

    /** After Answer was issued, the protected caller may legitimately hang up. */
    fun answerObserved(calls: List<MultiCallFact>, incomingId: String, protectedId: String?): Boolean {
        if (calls.none { it.id == incomingId && it.state == CallStatus.ACTIVE }) return false
        if (protectedId == null) return true
        val protectedCall = calls.firstOrNull { it.id == protectedId }
        return protectedCall == null || protectedCall.state == CallStatus.HOLDING || protectedCall.state in endedStates
    }

    fun addCall(calls: List<MultiCallFact>, platformAllows: Boolean): CallPreparation {
        if (!platformAllows) return blocked("Your phone or carrier cannot add another call right now.")
        if (unresolvedConference(calls)) return blocked("Call details are updating. Please try again.")
        val live = calls.filter { !it.hasParent && it.state !in endedStates }
        if (live.isEmpty()) return CallPreparation.Ready
        if (live.any { it.state !in conversationStates }) return blocked("Finish answering or connecting the current call first.")
        val active = live.filter { it.state == CallStatus.ACTIVE }
        if (active.size > 1) return blocked("The phone cannot safely hold all current calls.")
        val current = active.singleOrNull() ?: return CallPreparation.Ready
        if (!current.canHold) return blocked("The current call cannot be held, so another call cannot be added.")
        return CallPreparation.HoldFirst(current.id)
    }

    fun holdProgress(calls: List<MultiCallFact>, heldId: String, answerTargetId: String?): HoldProgress {
        if (unresolvedConference(calls)) return HoldProgress.CANCEL
        val target = answerTargetId?.let { id -> calls.singleOrNull { it.id == id && !it.hasParent } }
        if (answerTargetId != null && target == null) return HoldProgress.CANCEL
        val others = calls.filter { !it.hasParent && it.id != heldId && it.id != answerTargetId && it.state !in endedStates }
        if (others.any { it.state != CallStatus.HOLDING &&
                !(answerTargetId != null && it.state == CallStatus.RINGING) }) return HoldProgress.CANCEL
        val held = calls.singleOrNull { it.id == heldId }
        if (held?.hasParent == true) return HoldProgress.CANCEL
        // Some providers combine Hold and Answer. Callbacks may arrive in either order;
        // never send a second Answer or declare success while the protected call is active.
        if (target?.state == CallStatus.ACTIVE) {
            return when {
                answerObserved(calls, target.id, heldId) -> HoldProgress.ANSWERED
                held?.state == CallStatus.ACTIVE -> HoldProgress.WAIT
                else -> HoldProgress.CANCEL
            }
        }
        if (target != null && target.state != CallStatus.RINGING) return HoldProgress.CANCEL
        if (held == null || held.state in endedStates) return HoldProgress.CANCEL
        return when (held.state) {
            CallStatus.HOLDING -> HoldProgress.READY
            // Capabilities may be temporarily removed while the request is being processed.
            // They never count as success; wait for actual HOLDING or the bounded timeout.
            CallStatus.ACTIVE -> HoldProgress.WAIT
            else -> HoldProgress.CANCEL
        }
    }

    fun canSwap(calls: List<MultiCallFact>, activeId: String, heldId: String): Boolean {
        if (activeId == heldId || unresolvedConference(calls)) return false
        val active = calls.singleOrNull { it.id == activeId && !it.hasParent } ?: return false
        val held = calls.singleOrNull { it.id == heldId && !it.hasParent } ?: return false
        if (active.state != CallStatus.ACTIVE || held.state != CallStatus.HOLDING) return false
        if (calls.any { !it.hasParent && it.id != activeId && it.id != heldId && it.state !in endedStates }) return false
        // Resume the exact held Call once; Telecom owns the atomic hold/switch sequence.
        // Telephony may omit standalone HOLD on both roots while two calls exist.
        // Only a full same-account pair can use SUPPORT_HOLD for this native swap.
        if (active.canHold && held.canHold) return true
        return active.source != null && active.source == held.source &&
            (active.canHold || active.supportsHold) && (held.canHold || held.supportsHold)
    }

    fun conferenceSource(calls: List<MultiCallFact>, firstId: String, secondId: String): String? {
        if (firstId == secondId || unresolvedConference(calls)) return null
        val first = calls.singleOrNull { it.id == firstId && !it.hasParent } ?: return null
        val second = calls.singleOrNull { it.id == secondId && !it.hasParent } ?: return null
        if (first.state !in conversationStates || second.state !in conversationStates) return null
        if (calls.any { !it.hasParent && it.state == CallStatus.RINGING }) return null
        return when {
            secondId in first.conferenceableIds -> firstId
            firstId in second.conferenceableIds -> secondId
            else -> null
        }
    }

    fun canOperateConference(calls: List<MultiCallFact>, id: String, merge: Boolean): Boolean {
        val parent = calls.singleOrNull { it.id == id && !it.hasParent && it.isConference } ?: return false
        return parent.state in conversationStates &&
            (if (merge) parent.canMergeConference else parent.canSwapConference) &&
            calls.none { !it.hasParent && it.state == CallStatus.RINGING }
    }

    fun canManageParticipant(calls: List<MultiCallFact>, parentId: String, childId: String, separate: Boolean): Boolean {
        val parent = calls.singleOrNull { it.id == parentId && !it.hasParent && it.isConference } ?: return false
        val child = calls.singleOrNull { it.id == childId } ?: return false
        return parent.state in conversationStates && parent.canManageConference && child.hasParent &&
            child.parentId == parentId && childId in parent.childIds && child.state in conversationStates &&
            (if (separate) child.canSeparate else child.canDisconnect)
    }

    private fun unresolvedConference(calls: List<MultiCallFact>) = calls.any {
        it.hasParent && it.parentId == null && it.state !in endedStates
    }

    private fun blocked(message: String) = CallPreparation.Blocked(message)
}
