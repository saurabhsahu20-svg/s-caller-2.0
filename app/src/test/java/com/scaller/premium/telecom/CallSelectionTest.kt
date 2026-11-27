package com.scaller.premium.telecom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Regressions for call waiting, removed intents, and multiple simultaneous calls. */
class CallSelectionTest {
    private fun call(id: String, state: CallStatus) = CallInfo(id, id, "12345", state = state)

    @Test fun incomingCallWaitingTakesPriorityOverPreviouslyOpenedActiveCall() {
        val active = call("conversation", CallStatus.ACTIVE)
        val incoming = call("new-incoming", CallStatus.RINGING)
        assertEquals(incoming, listOf(active, incoming).primaryCall("conversation"))
    }

    @Test fun endingIncomingCallDoesNotDismissRemainingConversation() {
        val active = call("conversation", CallStatus.ACTIVE)
        val ended = call("new-incoming", CallStatus.DISCONNECTED)
        assertEquals(active, listOf(active, ended).primaryCall("new-incoming"))
        assertEquals(active, listOf(active).primaryCall("new-incoming"))
    }

    @Test fun staleNotificationIdStillAllowsShowingExistingCallWithoutRetargetingAnAction() {
        val active = call("current-call", CallStatus.ACTIVE)
        assertEquals(active, listOf(active).primaryCall("removed-call"))
        // UI selection is deliberately independent from actions: controller actions
        // require the exact ID in its Call map and do not invoke primaryCall().
    }

    @Test fun userCanInspectAHeldCallWhenThereIsNoIncomingCall() {
        val active = call("active", CallStatus.ACTIVE)
        val held = call("held", CallStatus.HOLDING)
        assertEquals(held, listOf(active, held).primaryCall("held"))
        assertEquals(active, listOf(held, active).primaryCall())
    }

    @Test fun onlyDisconnectedCallsNeverExposeLiveCallControls() {
        assertNull(listOf(call("ended-a", CallStatus.DISCONNECTED), call("ended-b", CallStatus.DISCONNECTED)).primaryCall("ended-a"))
        assertNull(emptyList<CallInfo>().primaryCall("removed"))
    }

    @Test fun outgoingAndHeldCallsRemainVisibleBeforeConnection() {
        val outgoing = call("outgoing", CallStatus.CONNECTING)
        val held = call("held", CallStatus.HOLDING)
        assertEquals(outgoing, listOf(outgoing).primaryCall())
        assertEquals(held, listOf(held).primaryCall())
    }
}
