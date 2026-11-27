package com.scaller.premium.telecom

import org.junit.Assert.*
import org.junit.Test

class MultiCallPolicyTest {
    private fun active(id: String = "first", hold: Boolean = true, source: String? = "carrier") =
        MultiCallFact(id, CallStatus.ACTIVE, canHold = hold, supportsHold = true, source = source)
    private fun ringing(id: String = "waiting", source: String? = null) =
        MultiCallFact(id, CallStatus.RINGING, source = source)
    private fun held(id: String = "second", resume: Boolean = true, source: String? = "carrier") =
        MultiCallFact(id, CallStatus.HOLDING, canHold = resume, supportsHold = true, source = source)

    @Test fun waitingAnswerNamesTheExactActiveCallToHold() {
        val calls = listOf(active(), ringing())
        assertEquals(CallPreparation.HoldFirst("first"), MultiCallPolicy.answer(calls, "waiting"))
    }

    @Test fun twoSameAccountCallsUseNativeHoldAndAnswerWithCurrentHoldOrHoldSupport() {
        val incoming = ringing(source = "carrier")
        val calls = listOf(active(), incoming)
        assertTrue(MultiCallPolicy.canAnswerWithNativeHold(calls, "waiting", "first"))
        assertEquals(CallPreparation.HoldFirst("first"), MultiCallPolicy.answer(calls, "waiting"))
        val waitingPair = listOf(active(hold = false), incoming)
        assertTrue(MultiCallPolicy.canAnswerWithNativeHold(waitingPair, "waiting", "first"))
        assertEquals(CallPreparation.HoldFirst("first"), MultiCallPolicy.answer(waitingPair, "waiting"))
        assertTrue(MultiCallPolicy.canAnswerWithNativeHold(calls + held("ended").copy(state = CallStatus.DISCONNECTED), "waiting", "first"))
    }

    @Test fun nativeWaitingAnswerStillRequiresTheActiveCallToSupportHolding() {
        val current = active(hold = false).copy(supportsHold = false)
        val calls = listOf(current, ringing(source = "carrier"))
        assertFalse(MultiCallPolicy.canAnswerWithNativeHold(calls, "waiting", "first"))
        assertTrue(MultiCallPolicy.answer(calls, "waiting") is CallPreparation.Blocked)
        assertTrue(MultiCallPolicy.canAnswerWithNativeHold(
            listOf(current.copy(canHold = true), ringing(source = "carrier")), "waiting", "first"))
    }

    @Test fun nativeAnswerNeverTreatsDifferentOrUnknownAccountsAsTheSameAccount() {
        val current = active(source = "telephony:UserHandle{0}:SIM-1")
        val incoming = ringing(source = "telephony:UserHandle{0}:SIM-2")
        for (calls in listOf(
            listOf(current, incoming),
            listOf(current, incoming.copy(source = null)),
            listOf(current.copy(source = null), incoming),
            listOf(current.copy(source = null), incoming.copy(source = null)),
        )) {
            assertFalse(MultiCallPolicy.canAnswerWithNativeHold(calls, "waiting", "first"))
            assertEquals(CallPreparation.HoldFirst("first"), MultiCallPolicy.answer(calls, "waiting"))
            val withoutCurrentHold = calls.map { if (it.id == "first") it.copy(canHold = false) else it }
            assertFalse(MultiCallPolicy.canAnswerWithNativeHold(withoutCurrentHold, "waiting", "first"))
            assertTrue(MultiCallPolicy.answer(withoutCurrentHold, "waiting") is CallPreparation.Blocked)
        }
    }

    @Test fun supportHoldCannotFreeAnOccupiedSlotByDroppingAThirdCall() {
        val pair = listOf(active(hold = false), ringing(source = "carrier"))
        for (third in listOf(held("third"), ringing("third"), active("third"),
            active("third").copy(state = CallStatus.CONNECTING))) {
            assertFalse(MultiCallPolicy.canAnswerWithNativeHold(pair + third, "waiting", "first"))
            assertTrue(MultiCallPolicy.answer(pair + third, "waiting") is CallPreparation.Blocked)
        }
    }

    @Test fun supportHoldNativeAnswerRequiresExactStatesAndTopLevelMembership() {
        val current = active(hold = false)
        val incoming = ringing(source = "carrier")
        for (state in CallStatus.entries.filter { it != CallStatus.RINGING }) {
            assertFalse(MultiCallPolicy.canAnswerWithNativeHold(
                listOf(current, incoming.copy(state = state)), "waiting", "first"))
        }
        for (state in CallStatus.entries.filter { it != CallStatus.ACTIVE }) {
            assertFalse(MultiCallPolicy.canAnswerWithNativeHold(
                listOf(current.copy(state = state), incoming), "waiting", "first"))
        }
        assertFalse(MultiCallPolicy.canAnswerWithNativeHold(
            listOf(current.copy(hasParent = true, parentId = "conference"), incoming), "waiting", "first"))
        assertFalse(MultiCallPolicy.canAnswerWithNativeHold(
            listOf(current, incoming.copy(hasParent = true, parentId = "conference")), "waiting", "first"))
        assertFalse(MultiCallPolicy.canAnswerWithNativeHold(
            listOf(current, incoming, active("unresolved-child").copy(hasParent = true)), "waiting", "first"))
    }

    @Test fun thirdLiveCallPreventsNativeAnswerEvenWhenAccountsMatch() {
        val pair = listOf(active(), ringing(source = "carrier"))
        for (third in listOf(held("third"), ringing("third"), active("third"),
            active("third").copy(state = CallStatus.CONNECTING))) {
            assertFalse(MultiCallPolicy.canAnswerWithNativeHold(pair + third, "waiting", "first"))
        }
    }

    @Test fun nativeAnswerRequiresTheExactIncomingAndProtectedCallIdentities() {
        val calls = listOf(active(), ringing(source = "carrier"))
        assertFalse(MultiCallPolicy.canAnswerWithNativeHold(calls, "removed", "first"))
        assertFalse(MultiCallPolicy.canAnswerWithNativeHold(calls, "waiting", "removed"))
        assertFalse(MultiCallPolicy.canAnswerWithNativeHold(calls, "waiting", "waiting"))
        assertFalse(MultiCallPolicy.canAnswerWithNativeHold(listOf(active(), active("waiting")), "waiting", "first"))
        assertFalse(MultiCallPolicy.canAnswerWithNativeHold(listOf(active(), ringing("replacement", "carrier")), "waiting", "first"))
    }

    @Test fun answeringDropsForegroundWarningOverridesAnAdvertisedHoldCapability() {
        val incoming = ringing(source = "carrier").copy(answeringDropsForeground = true)
        for (hold in listOf(true, false)) {
            val calls = listOf(active(hold = hold), incoming)
            assertTrue(MultiCallPolicy.answer(calls, "waiting") is CallPreparation.Blocked)
            assertFalse(MultiCallPolicy.canAnswerWithNativeHold(calls, "waiting", "first"))
        }
        assertEquals(CallPreparation.Ready, MultiCallPolicy.answer(listOf(incoming), "waiting"))
    }

    @Test fun unsupportedCurrentHoldNeverUsesSupportHoldAsADisconnectFallback() {
        val calls = listOf(active(hold = false), ringing())
        assertTrue(MultiCallPolicy.answer(calls, "waiting") is CallPreparation.Blocked)
        assertTrue(MultiCallPolicy.addCall(calls.take(1), platformAllows = true) is CallPreparation.Blocked)
    }

    @Test fun incomingWithoutAnActiveCallCanBeAnsweredIncludingAnotherRingingLine() {
        assertEquals(CallPreparation.Ready, MultiCallPolicy.answer(listOf(ringing()), "waiting"))
        assertEquals(CallPreparation.Ready, MultiCallPolicy.answer(listOf(held(), ringing()), "waiting"))
        assertEquals(CallPreparation.Ready, MultiCallPolicy.answer(listOf(ringing("other"), ringing()), "waiting"))
    }

    @Test fun staleAnswerNeverTargetsADifferentIncomingCall() {
        assertTrue(MultiCallPolicy.answer(listOf(ringing("replacement")), "removed") is CallPreparation.Blocked)
        assertTrue(MultiCallPolicy.answer(listOf(active("waiting")), "waiting") is CallPreparation.Blocked)
    }

    @Test fun multipleActiveCallsOrConnectingCallBlockHoldAndAnswer() {
        assertTrue(MultiCallPolicy.answer(listOf(active(), active("other"), ringing()), "waiting") is CallPreparation.Blocked)
        assertTrue(MultiCallPolicy.answer(listOf(active().copy(state = CallStatus.CONNECTING), ringing()), "waiting") is CallPreparation.Blocked)
    }

    @Test fun holdRequestMustWaitForObservedHoldingEvenWhenCapabilitiesChange() {
        assertEquals(HoldProgress.WAIT, MultiCallPolicy.holdProgress(listOf(active(), ringing()), "first", "waiting"))
        assertEquals(HoldProgress.WAIT, MultiCallPolicy.holdProgress(listOf(active(hold = false), ringing()), "first", "waiting"))
        assertEquals(HoldProgress.READY, MultiCallPolicy.holdProgress(listOf(held("first"), ringing()), "first", "waiting"))
    }

    @Test fun answeredWaitingCallCompletesIfProtectedCallerHangsUpOrIsRemoved() {
        val answered = active("waiting")
        for (state in listOf(CallStatus.HOLDING, CallStatus.DISCONNECTING, CallStatus.DISCONNECTED)) {
            assertTrue(MultiCallPolicy.answerObserved(listOf(active().copy(state = state), answered), "waiting", "first"))
        }
        assertTrue(MultiCallPolicy.answerObserved(listOf(answered), "waiting", "first"))
        assertTrue(MultiCallPolicy.answerObserved(listOf(answered), "waiting", null))
    }

    @Test fun answerCompletionStillRequiresExactIncomingActiveAndProtectedCallNotActive() {
        assertFalse(MultiCallPolicy.answerObserved(listOf(active(), active("waiting")), "waiting", "first"))
        for (state in listOf(CallStatus.RINGING, CallStatus.CONNECTING, CallStatus.DISCONNECTED)) {
            val incoming = ringing().copy(state = state)
            assertFalse(MultiCallPolicy.answerObserved(listOf(held("first"), incoming), "waiting", "first"))
            assertFalse(MultiCallPolicy.answerObserved(listOf(incoming), "waiting", "first"))
        }
        assertFalse(MultiCallPolicy.answerObserved(listOf(held("first"), active("replacement")), "waiting", "first"))
        assertFalse(MultiCallPolicy.answerObserved(listOf(active("replacement")), "waiting", "first"))
        assertFalse(MultiCallPolicy.answerObserved(listOf(active(), held("different-call"), active("waiting")), "waiting", "first"))
    }

    @Test fun lateHoldCannotAnswerARemovedOrReplacedIncomingCall() {
        val firstHeld = held("first")
        assertEquals(HoldProgress.CANCEL, MultiCallPolicy.holdProgress(listOf(firstHeld), "first", "waiting"))
        assertEquals(HoldProgress.CANCEL, MultiCallPolicy.holdProgress(listOf(firstHeld, ringing("replacement")), "first", "waiting"))
        assertEquals(HoldProgress.CANCEL, MultiCallPolicy.holdProgress(listOf(firstHeld, active("replacement")), "first", "waiting"))
    }

    @Test fun atomicHoldAndAnswerAcceptsEitherCallbackOrderWithoutAnotherAnswer() {
        assertEquals(HoldProgress.WAIT, MultiCallPolicy.holdProgress(listOf(active(), active("waiting")), "first", "waiting"))
        assertEquals(HoldProgress.ANSWERED, MultiCallPolicy.holdProgress(listOf(held("first"), active("waiting")), "first", "waiting"))
        assertEquals(HoldProgress.READY, MultiCallPolicy.holdProgress(listOf(held("first"), ringing()), "first", "waiting"))
        assertEquals(HoldProgress.CANCEL, MultiCallPolicy.holdProgress(listOf(held("first"), active("waiting"), active("other")), "first", "waiting"))
    }

    @Test fun automaticallyAnsweredExactCallCompletesWhenProtectedCallerEnds() {
        for (state in listOf(CallStatus.DISCONNECTING, CallStatus.DISCONNECTED)) {
            assertEquals(HoldProgress.ANSWERED, MultiCallPolicy.holdProgress(
                listOf(active().copy(state = state), active("waiting")), "first", "waiting"))
        }
        assertEquals(HoldProgress.ANSWERED, MultiCallPolicy.holdProgress(listOf(active("waiting")), "first", "waiting"))
        assertEquals(HoldProgress.CANCEL, MultiCallPolicy.holdProgress(listOf(active("replacement")), "first", "waiting"))
    }

    @Test fun removedFirstCallOrNewActiveCallCancelsPendingPreparation() {
        assertEquals(HoldProgress.CANCEL, MultiCallPolicy.holdProgress(listOf(ringing()), "first", "waiting"))
        assertEquals(HoldProgress.CANCEL, MultiCallPolicy.holdProgress(listOf(held("first"), active("new"), ringing()), "first", "waiting"))
        assertEquals(HoldProgress.CANCEL, MultiCallPolicy.holdProgress(listOf(active().copy(state = CallStatus.DISCONNECTED), ringing()), "first", "waiting"))
    }

    @Test fun pendingAdditionalCallCancelsIfIncomingCallArrives() {
        assertEquals(HoldProgress.CANCEL, MultiCallPolicy.holdProgress(listOf(held("first"), ringing()), "first", null))
        assertEquals(HoldProgress.READY, MultiCallPolicy.holdProgress(listOf(held("first")), "first", null))
    }

    @Test fun addCallNeedsBothPlatformAvailabilityAndSafeStates() {
        assertTrue(MultiCallPolicy.addCall(listOf(active()), false) is CallPreparation.Blocked)
        assertEquals(CallPreparation.HoldFirst("first"), MultiCallPolicy.addCall(listOf(active()), true))
        assertEquals(CallPreparation.Ready, MultiCallPolicy.addCall(listOf(held()), true))
        assertTrue(MultiCallPolicy.addCall(listOf(ringing()), true) is CallPreparation.Blocked)
        assertTrue(MultiCallPolicy.addCall(listOf(active().copy(state = CallStatus.DIALING)), true) is CallPreparation.Blocked)
    }

    @Test fun platformEmergencyAndUnavailableClassificationAlwaysUseNativePlacement() {
        assertTrue(MultiCallPolicy.useNativePlacement(true, hasOngoingCalls = true))
        assertTrue(MultiCallPolicy.useNativePlacement(null, hasOngoingCalls = true))
        assertTrue(MultiCallPolicy.useNativePlacement(false, hasOngoingCalls = false))
        assertFalse(MultiCallPolicy.useNativePlacement(false, hasOngoingCalls = true))
    }

    @Test fun swapTargetsExactActiveAndResumableHeldPair() {
        val calls = listOf(active(), held())
        assertTrue(MultiCallPolicy.canSwap(calls, "first", "second"))
        assertFalse(MultiCallPolicy.canSwap(calls, "second", "first"))
        assertFalse(MultiCallPolicy.canSwap(calls, "first", "first"))
        assertFalse(MultiCallPolicy.canSwap(calls, "first", "removed"))
        assertFalse(MultiCallPolicy.canSwap(listOf(active(), held(resume = false).copy(supportsHold = false)), "first", "second"))
    }

    @Test fun sameAccountSwapSupportsOccupiedHoldSlotWithoutOpeningCrossAccountFallback() {
        assertTrue(MultiCallPolicy.canSwap(listOf(active(hold = false), held()), "first", "second"))
        assertTrue(MultiCallPolicy.canSwap(listOf(active(hold = true, source = "sim-1"), held(source = "sim-2")), "first", "second"))
        assertFalse(MultiCallPolicy.canSwap(listOf(active(hold = false, source = "other"), held()), "first", "second"))
        assertFalse(MultiCallPolicy.canSwap(listOf(active(hold = false, source = null), held(source = null)), "first", "second"))
        assertFalse(MultiCallPolicy.canSwap(listOf(active(hold = false).copy(supportsHold = false), held()), "first", "second"))
    }

    @Test fun nativeSwapSupportsHoldCapabilitySuppressedOnEitherOrBothSameAccountCalls() {
        assertTrue(MultiCallPolicy.canSwap(listOf(active(), held(resume = false)), "first", "second"))
        assertTrue(MultiCallPolicy.canSwap(listOf(active(hold = false), held(resume = false)), "first", "second"))
        assertFalse(MultiCallPolicy.canSwap(listOf(active(hold = false).copy(supportsHold = false),
            held(resume = false)), "first", "second"))
        assertFalse(MultiCallPolicy.canSwap(listOf(active(hold = false),
            held(resume = false).copy(supportsHold = false)), "first", "second"))
    }

    @Test fun heldSupportHoldNeverEnablesCrossAccountOrThirdCallSwap() {
        val current = active(source = "telephony:UserHandle{0}:SIM-1")
        for (source in listOf(null, "telephony:UserHandle{0}:SIM-2")) {
            assertFalse(MultiCallPolicy.canSwap(listOf(current, held(resume = false, source = source)), "first", "second"))
        }
        assertFalse(MultiCallPolicy.canSwap(listOf(active(hold = false, source = null),
            held(resume = false, source = null)), "first", "second"))
        val pair = listOf(active(hold = false), held(resume = false))
        for (third in listOf(ringing(), held("third"), active("third"))) {
            assertFalse(MultiCallPolicy.canSwap(pair + third, "first", "second"))
        }
    }

    @Test fun thirdIncomingOrLiveCallPreventsAmbiguousSwap() {
        assertFalse(MultiCallPolicy.canSwap(listOf(active(), held(), ringing()), "first", "second"))
        assertFalse(MultiCallPolicy.canSwap(listOf(active(), held(), held("third")), "first", "second"))
        assertTrue(MultiCallPolicy.canSwap(listOf(active(), held(), ringing().copy(state = CallStatus.DISCONNECTED)), "first", "second"))
    }

    @Test fun mergeUsesOnlyCurrentAdvertisedPairAndHonorsRelationDirection() {
        val first = active().copy(conferenceableIds = setOf("second"))
        assertEquals("first", MultiCallPolicy.conferenceSource(listOf(first, held()), "first", "second"))
        assertEquals("first", MultiCallPolicy.conferenceSource(listOf(first, held()), "second", "first"))
        assertNull(MultiCallPolicy.conferenceSource(listOf(active(), held()), "first", "second"))
        assertNull(MultiCallPolicy.conferenceSource(listOf(first, held("replacement")), "first", "second"))
        assertNull(MultiCallPolicy.conferenceSource(listOf(first), "first", "first"))
    }

    @Test fun conferenceRelationCannotAuthorizeARingingOrChildCallMerge() {
        val first = active().copy(conferenceableIds = setOf("second"))
        assertNull(MultiCallPolicy.conferenceSource(listOf(first, ringing("second")), "first", "second"))
        assertNull(MultiCallPolicy.conferenceSource(listOf(first, held().copy(hasParent = true, parentId = "first")), "first", "second"))
        assertNull(MultiCallPolicy.conferenceSource(listOf(first, held(), ringing()), "first", "second"))
    }

    @Test fun conferenceMergeAndConferenceSwapHaveIndependentCapabilities() {
        val conference = active("conference").copy(isConference = true, canMergeConference = true)
        assertTrue(MultiCallPolicy.canOperateConference(listOf(conference), "conference", merge = true))
        assertFalse(MultiCallPolicy.canOperateConference(listOf(conference), "conference", merge = false))
        assertFalse(MultiCallPolicy.canOperateConference(listOf(conference.copy(isConference = false)), "conference", merge = true))
        assertFalse(MultiCallPolicy.canOperateConference(listOf(conference, ringing()), "conference", merge = true))
    }

    @Test fun participantActionRequiresMatchingParentMembershipAndBothCapabilities() {
        val parent = active("parent").copy(isConference = true, childIds = setOf("child"), canManageConference = true)
        val child = active("child").copy(hasParent = true, parentId = "parent", canSeparate = true, canDisconnect = true)
        val calls = listOf(parent, child)
        assertTrue(MultiCallPolicy.canManageParticipant(calls, "parent", "child", separate = true))
        assertTrue(MultiCallPolicy.canManageParticipant(calls, "parent", "child", separate = false))
        assertFalse(MultiCallPolicy.canManageParticipant(calls, "other-parent", "child", separate = false))
        assertFalse(MultiCallPolicy.canManageParticipant(listOf(parent, child.copy(parentId = "new-parent")), "parent", "child", separate = false))
        assertFalse(MultiCallPolicy.canManageParticipant(listOf(parent.copy(childIds = emptySet()), child), "parent", "child", separate = false))
        assertFalse(MultiCallPolicy.canManageParticipant(listOf(parent.copy(canManageConference = false), child), "parent", "child", separate = false))
        assertFalse(MultiCallPolicy.canManageParticipant(listOf(parent, child.copy(canSeparate = false)), "parent", "child", separate = true))
    }

    @Test fun childArrivingBeforeParentNeverProducesAnEmptyCallScreen() {
        val child = active("child").copy(hasParent = true)
        assertEquals(setOf("child"), MultiCallPolicy.visibleCallIds(listOf(child)))
        val parent = active("parent").copy(isConference = true, childIds = setOf("child"))
        assertEquals(setOf("parent"), MultiCallPolicy.visibleCallIds(listOf(parent, child.copy(parentId = "parent"))))
        assertTrue(MultiCallPolicy.answer(listOf(child, ringing()), "waiting") is CallPreparation.Blocked)
    }

    @Test fun holdPreparationCannotContinueAfterCallBecomesAConferenceMember() {
        val child = held("first").copy(hasParent = true, parentId = "parent")
        val parent = active("parent").copy(isConference = true, childIds = setOf("first"))
        assertEquals(HoldProgress.CANCEL, MultiCallPolicy.holdProgress(listOf(parent, child, ringing()), "first", "waiting"))
    }
}
