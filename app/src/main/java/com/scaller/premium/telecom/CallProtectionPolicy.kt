package com.scaller.premium.telecom

/** The earpiece is the only route for which a near face should blank call controls. */
internal fun needsNearEarProtection(calls: List<CallInfo>, output: AudioOutputType?): Boolean =
    output == AudioOutputType.EARPIECE && calls.any {
        !it.requiresAccountSelection && it.state in setOf(CallStatus.ACTIVE, CallStatus.DIALING, CallStatus.CONNECTING)
    }

/** Each real incoming call gets at most one supplemental, permission-gated UI attempt. */
internal class IncomingPresentationGate {
    private val observed = mutableSetOf<String>()

    fun newRingingIds(calls: List<CallInfo>): List<String> {
        observed.retainAll(calls.map { it.id }.toSet())
        return calls.filter { it.state == CallStatus.RINGING && observed.add(it.id) }.map { it.id }
    }

    fun clear() = observed.clear()
}

internal fun allowLockedIncomingPresentation(
    defaultPhone: Boolean,
    notificationsAllowed: Boolean,
    highImportance: Boolean,
    fullScreenAllowed: Boolean,
    interruptionsAllowed: Boolean,
    lockedOrScreenOff: Boolean,
    alreadyVisible: Boolean,
): Boolean = defaultPhone && notificationsAllowed && highImportance && fullScreenAllowed &&
    interruptionsAllowed && lockedOrScreenOff && !alreadyVisible

/** Reject the rest of an interrupted touch sequence, even if the face has moved away. */
internal class CallTouchSequenceGate {
    private var discarded = false
    private var active = false

    fun interrupt() { if (active) discarded = true }

    fun consume(down: Boolean, ended: Boolean, nearEar: Boolean): Boolean {
        if (down) {
            active = true
            discarded = nearEar
        } else if (nearEar && active) discarded = true
        val consume = nearEar || discarded
        if (ended) { active = false; discarded = false }
        return consume
    }
}
