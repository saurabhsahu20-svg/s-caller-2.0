package com.scaller.premium.telecom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallProtectionPolicyTest {
    private fun call(id: String = "one", state: CallStatus = CallStatus.ACTIVE) =
        CallInfo(id, "Sample", "+15551230001", state = state)

    @Test
    fun earpieceProtectsDialingConnectingAndActive_butNotRingingHoldOrEnded() {
        CallStatus.values().forEach { state ->
            assertEquals(state.name, state in setOf(CallStatus.ACTIVE, CallStatus.DIALING, CallStatus.CONNECTING),
                needsNearEarProtection(listOf(call(state = state)), AudioOutputType.EARPIECE))
        }
        assertFalse(needsNearEarProtection(emptyList(), AudioOutputType.EARPIECE))
        assertFalse(needsNearEarProtection(listOf(call(state = CallStatus.CONNECTING).copy(requiresAccountSelection = true)), AudioOutputType.EARPIECE))
    }

    @Test
    fun externalAudioAndUnknownRoutesNeverHideControls_waitingCallKeepsActiveEarProtected() {
        (AudioOutputType.values().filter { it != AudioOutputType.EARPIECE } + listOf(null)).forEach { route ->
            assertFalse("No near-ear lock on $route", needsNearEarProtection(listOf(call()), route))
        }
        assertTrue(needsNearEarProtection(listOf(call(), call("waiting", CallStatus.RINGING)), AudioOutputType.EARPIECE))
        assertFalse(needsNearEarProtection(listOf(call(state = CallStatus.HOLDING), call("waiting", CallStatus.RINGING)), AudioOutputType.EARPIECE))
    }

    @Test
    fun incomingPresentationRequiresEveryPermissionAndLockedScreen_andNeverOverridesVisibleUi() {
        fun allowed(values: List<Boolean>, visible: Boolean = false) = allowLockedIncomingPresentation(
            defaultPhone = values[0], notificationsAllowed = values[1], highImportance = values[2],
            fullScreenAllowed = values[3], interruptionsAllowed = values[4], lockedOrScreenOff = values[5],
            alreadyVisible = visible)
        val all = List(6) { true }
        assertTrue(allowed(all))
        all.indices.forEach { denied -> assertFalse("Denied condition $denied must block fallback", allowed(all.mapIndexed { index, value -> index != denied && value })) }
        assertFalse(allowed(all, visible = true))
    }

    @Test
    fun ringingUpdatesGetOneAttempt_onlyFreshCallCanScheduleAgain() {
        val gate = IncomingPresentationGate()
        assertTrue(gate.newRingingIds(listOf(call(state = CallStatus.CONNECTING))).isEmpty())
        assertEquals(listOf("one"), gate.newRingingIds(listOf(call(state = CallStatus.RINGING))))
        assertTrue(gate.newRingingIds(listOf(call(state = CallStatus.RINGING).copy(displayName = "Resolved name"))).isEmpty())
        assertEquals(listOf("two"), gate.newRingingIds(listOf(call(), call("two", CallStatus.RINGING))))
        assertTrue(gate.newRingingIds(listOf(call(), call("two", CallStatus.RINGING))).isEmpty())
        gate.clear()
        assertEquals(listOf("two"), gate.newRingingIds(listOf(call("two", CallStatus.RINGING))))
    }

    @Test
    fun nearEarCancelsAStartedGesture_andFarUpCannotClickThrough() {
        val gate = CallTouchSequenceGate()
        assertFalse(gate.consume(down = true, ended = false, nearEar = false))
        gate.interrupt()
        assertTrue(gate.consume(down = false, ended = false, nearEar = true))
        assertTrue(gate.consume(down = false, ended = true, nearEar = false))
        assertFalse(gate.consume(down = true, ended = false, nearEar = false))
        assertFalse(gate.consume(down = false, ended = true, nearEar = false))
    }

    @Test
    fun nearEarDownAndCancelledSequencesNeverBecomeFreshClicks() {
        val gate = CallTouchSequenceGate()
        assertTrue(gate.consume(down = true, ended = false, nearEar = true))
        assertTrue(gate.consume(down = false, ended = true, nearEar = false))
        assertFalse(gate.consume(down = true, ended = false, nearEar = false))
        gate.interrupt()
        assertTrue(gate.consume(down = false, ended = true, nearEar = false))
        assertFalse(gate.consume(down = true, ended = false, nearEar = false))
        assertFalse(gate.consume(down = false, ended = true, nearEar = false))
    }
}
