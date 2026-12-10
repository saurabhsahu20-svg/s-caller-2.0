package com.scaller.premium.ui

import com.scaller.premium.telecom.CallInfo
import com.scaller.premium.telecom.CallStatus
import com.scaller.premium.telecom.CallerVerification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallerIdentificationTest {
    private fun caller(
        name: String = "+918085808586",
        number: String = "+918085808586",
        saved: String? = null,
        verification: CallerVerification = CallerVerification.NOT_VERIFIED,
        suppliedByNetwork: Boolean = false,
    ) = CallInfo(
        id = "fixture", displayName = name, number = number,
        state = CallStatus.RINGING, savedContactName = saved,
        callerVerification = verification, networkCallerName = suppliedByNetwork,
    )

    @Test fun savedContactAndVerifiedNumberAreTwoIndependentFacts() {
        val badges = caller(name = "Saved Name", saved = "Saved Name",
            verification = CallerVerification.PASSED).let(::callerIdentificationBadges)
        assertEquals(listOf("Saved contact", "Network verified number"), badges.map { it.label })
        assertTrue(badges.all { it.positive })
    }

    @Test fun failedVerificationDoesNotEraseARealPhonebookMatch() {
        val badges = caller(name = "Mom", saved = "Mom",
            verification = CallerVerification.FAILED).let(::callerIdentificationBadges)
        assertEquals(listOf("Saved contact", "Caller number verification failed"),
            badges.map { it.label })
        assertTrue(badges.last().warning)
    }

    @Test fun networkNameIsNotClaimedAsPhonebookIdentityOrVerified() {
        val badges = caller(name = "A Network Label", suppliedByNetwork = true)
            .let(::callerIdentificationBadges)
        assertEquals(listOf("Caller name supplied by network"), badges.map { it.label })
        assertFalse(badges.single().positive)
    }

    @Test fun unknownAndPrivateCallersAreNotCalledScams() {
        assertEquals("Unknown or unverified number",
            callerIdentificationBadges(caller()).single().label)
        assertEquals("Private or hidden caller",
            callerIdentificationBadges(caller(name = "Private caller", number = "")).single().label)
    }

    @Test fun noCallerIdentificationWhenThereIsNoIncomingCall() {
        assertTrue(callerIdentificationBadges(
            caller().copy(state = CallStatus.ACTIVE)).isEmpty())
        assertTrue(callerIdentificationBadges(
            caller().copy(isConference = true)).isEmpty())
    }
}
