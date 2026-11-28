package com.scaller.premium.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CallingSimPreferenceTest {
    private val first = callingAccountKey("com.example/.Calls", "subscription:1", 0)
    private val second = callingAccountKey("com.example/.Calls", "subscription:2", 0)

    @Test fun systemDefaultDoesNotRequireAccountEnumeration() {
        assertEquals(CallingSimDecision.SystemDefault, resolveCallingSim(CallingSimPreference(), emptyList(), false))
        assertEquals(CallingSimDecision.SystemDefault, resolveCallingSim(CallingSimPreference(), listOf(first, second), true))
    }

    @Test fun askEachTimeRequestsAChoiceEvenForOneVisibleAccount() {
        val preference = CallingSimPreference(CallingSimMode.ASK)
        assertEquals(CallingSimDecision.Choose, resolveCallingSim(preference, listOf(first), true))
        assertEquals(CallingSimDecision.Choose, resolveCallingSim(preference, listOf(first, second), true))
        assertEquals(CallingSimDecision.Choose, resolveCallingSim(preference, listOf(""), true))
    }

    @Test fun noVisibleSimLetsAndroidHandleEmergencyAndNoSimRoutingForAsk() {
        assertEquals(CallingSimDecision.SystemDefault,
            resolveCallingSim(CallingSimPreference(CallingSimMode.ASK), emptyList(), true))
    }

    @Test fun permissionLossIsNotInterpretedAsSimRemovalOrDefaultConsent() {
        assertEquals(CallingSimDecision.PermissionRequired,
            resolveCallingSim(CallingSimPreference(CallingSimMode.ASK), emptyList(), false))
        assertEquals(CallingSimDecision.PermissionRequired,
            resolveCallingSim(CallingSimPreference.saved(first, "Carrier"), listOf(first), false))
    }

    @Test fun savedIdentitySurvivesReorderingAndSameCarrierLabels() {
        val saved = CallingSimPreference.saved(first, "Carrier")
        assertEquals(CallingSimDecision.Selected(first), resolveCallingSim(saved, listOf(second, first), true))
        assertEquals(CallingSimDecision.Selected(first), resolveCallingSim(saved, listOf(first, second), true))
    }

    @Test fun unavailableSavedSimNeverSilentlyUsesAnotherAccountOrSystemDefault() {
        val saved = CallingSimPreference.saved(first, "Carrier")
        assertEquals(CallingSimDecision.SavedUnavailable, resolveCallingSim(saved, listOf(second), true))
        assertEquals(CallingSimDecision.SavedUnavailable, resolveCallingSim(saved, emptyList(), true))
        assertEquals(CallingSimDecision.SavedUnavailable,
            resolveCallingSim(CallingSimPreference(CallingSimMode.SAVED, "", "Carrier"), listOf(""), true))
    }

    @Test fun recognizedEmergencyUsesPlatformRoutingDespiteSavedSimRemovalOrMissingSimPermission() {
        val saved = CallingSimPreference.saved(first, "Carrier")
        assertEquals(CallingSimDecision.SystemDefault, resolveCallingSim(saved, emptyList(), true, platformEmergency = true))
        assertEquals(CallingSimDecision.SystemDefault, resolveCallingSim(saved, listOf(second), false, platformEmergency = true))
        assertEquals(CallingSimDecision.SystemDefault,
            resolveCallingSim(CallingSimPreference(CallingSimMode.ASK), emptyList(), false, platformEmergency = true))
    }

    @Test fun UnknownEmergencyClassificationDoesNotAuthorizeADifferentSim() {
        val saved = CallingSimPreference.saved(first, "Carrier")
        assertEquals(CallingSimDecision.SavedUnavailable, resolveCallingSim(saved, listOf(second), true, platformEmergency = null))
        assertEquals(CallingSimDecision.PermissionRequired, resolveCallingSim(saved, emptyList(), false, platformEmergency = null))
        assertEquals(CallingSimDecision.PermissionRequired,
            resolveCallingSim(CallingSimPreference(CallingSimMode.ASK), emptyList(), false, platformEmergency = null))
        assertEquals(CallingSimDecision.Choose,
            resolveCallingSim(CallingSimPreference(CallingSimMode.ASK), listOf(first), true, platformEmergency = null))
    }

    @Test fun opaqueAccountDelimitersAndUserProfilesCannotCollide() {
        assertNotEquals(callingAccountKey("a", "bc", 0), callingAccountKey("ab", "c", 0))
        assertNotEquals(callingAccountKey("a:b", "c", 0), callingAccountKey("a", "b:c", 0))
        assertNotEquals(callingAccountKey("service", "same-id", 0), callingAccountKey("service", "same-id", 10))
        assertNotEquals(callingAccountKey("service-a", "same-id", 0), callingAccountKey("service-b", "same-id", 0))
    }

    @Test fun missingStableIdentityCannotBecomeASavedPreference() {
        assertThrows(IllegalArgumentException::class.java) { CallingSimPreference.saved("", "Carrier") }
        assertThrows(IllegalArgumentException::class.java) { callingAccountKey("service", "id", -1) }
    }
}
