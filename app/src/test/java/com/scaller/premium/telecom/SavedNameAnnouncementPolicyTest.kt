package com.scaller.premium.telecom

import org.junit.Assert.*
import org.junit.Test

class SavedNameAnnouncementPolicyTest {
    private fun ring(saved: String? = "Asha", id: String = "ring-1") =
        CallInfo(id, "Untrusted network name", "+15551230001", state = CallStatus.RINGING, savedContactName = saved)

    @Test fun unknownOrNetworkNamedCallIsNeverSpoken() {
        assertNull(SavedNameAnnouncementPolicy().next(listOf(ring(null)), true, true))
    }

    @Test fun numberFallbackInSavedContactIsNeverSpoken() {
        for (name in listOf("+1 (555) 123-0001", "१२३४५६७८९", " ", "☎️")) {
            assertNull(SavedNameAnnouncementPolicy().next(listOf(ring(name)), true, true))
        }
    }

    @Test fun lateTrustedLookupCanProvideANameIncludingNonLatinLetters() {
        val policy = SavedNameAnnouncementPolicy()
        assertNull(policy.next(listOf(ring(null)), true, true))
        assertEquals("आशा", policy.next(listOf(ring("आशा")), true, true)?.savedName)
    }

    @Test fun announcementIsOptInAndSuppressedByAudioPolicy() {
        val policy = SavedNameAnnouncementPolicy()
        assertNull(policy.next(listOf(ring()), false, true))
        assertNull(policy.next(listOf(ring()), true, false))
        assertNotNull(policy.next(listOf(ring()), true, true))
    }

    @Test fun callWaitingDoesNotSpeakIntoAnotherConversation() {
        for (state in listOf(CallStatus.ACTIVE, CallStatus.HOLDING, CallStatus.DIALING, CallStatus.CONNECTING)) {
            val other = ring(id = "other").copy(state = state)
            assertNull(SavedNameAnnouncementPolicy().next(listOf(ring(), other), true, true))
        }
    }

    @Test fun answerRemovalSettingChangeAndDndInvalidatePendingSpeech() {
        val policy = SavedNameAnnouncementPolicy()
        val candidate = policy.next(listOf(ring()), true, true)!!
        assertTrue(policy.mayContinue(candidate, listOf(ring()), true, true))
        assertFalse(policy.mayContinue(candidate, listOf(ring().copy(state = CallStatus.ACTIVE)), true, true))
        assertFalse(policy.mayContinue(candidate, emptyList(), true, true))
        assertFalse(policy.mayContinue(candidate, listOf(ring()), false, true))
        assertFalse(policy.mayContinue(candidate, listOf(ring()), true, false))
        assertFalse(policy.mayContinue(candidate, listOf(ring("Different contact")), true, true))
    }

    @Test fun silencingCancelsPendingSpeechAndPreventsLateContactLookupSpeech() {
        val policy = SavedNameAnnouncementPolicy()
        val candidate = policy.next(listOf(ring()), true, true)!!
        policy.silence(listOf("ring-1", "ring-2"))
        assertFalse(policy.mayContinue(candidate, listOf(ring()), true, true))
        assertNull(policy.next(listOf(ring(id = "ring-2")), true, true))
    }

    @Test fun nameRefreshOrSettingToggleDoesNotRepeatOneCallAnnouncement() {
        val policy = SavedNameAnnouncementPolicy()
        assertNotNull(policy.next(listOf(ring()), true, true))
        assertNull(policy.next(listOf(ring("Updated contact")), true, true))
        assertNull(policy.next(listOf(ring()), false, true))
        assertNull(policy.next(listOf(ring()), true, true))
        policy.reconcile(emptyList())
        assertNotNull(policy.next(listOf(ring(id = "new-call")), true, true))
    }

    @Test fun speechRemovesControlsAndBoundsContactContent() {
        val policy = SavedNameAnnouncementPolicy()
        val candidate = policy.next(listOf(ring("  Asha\n\u202E  " + "x".repeat(200))), true, true)!!
        assertTrue(candidate.savedName.startsWith("Asha "))
        assertEquals(120, candidate.savedName.length)
        assertFalse(candidate.savedName.contains('\n'))
        assertFalse(candidate.savedName.contains('\u202E'))
    }
}
