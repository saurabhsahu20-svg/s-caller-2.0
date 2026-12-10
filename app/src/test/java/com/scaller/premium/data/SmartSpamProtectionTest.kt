package com.scaller.premium.data

import com.scaller.premium.telecom.CallerVerification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartSpamProtectionTest {
    @Test fun unknownUnverifiedNumberIsNotAConfirmedScam() {
        val v = SmartSpamEngine.assess("+918085808586", false,
            CallerVerification.NOT_VERIFIED, null)
        assertFalse(v.showWarning)
        assertEquals(WarningStrength.NONE, v.strength)
    }

    @Test fun savedContactIsNotFlaggedBecauseItsNameMentionsLoan() {
        val v = SmartSpamEngine.assess("My Loan Manager", true,
            CallerVerification.NOT_VERIFIED, null)
        assertEquals(WarningStrength.NONE, v.strength)
    }

    @Test fun networkVerificationFailureGivesCautionNotAccusation() {
        val v = SmartSpamEngine.assess("+918085808586", false,
            CallerVerification.FAILED, null)
        assertEquals(WarningStrength.CAUTION, v.strength)
        assertTrue(v.explanation.contains("does not prove"))
    }

    @Test fun telecomCallerLabelsSuggestLoanOrTelemarketingWithoutDatabaseClaim() {
        val loan = SmartSpamEngine.assess("Instant Loan Offer", false,
            CallerVerification.NOT_VERIFIED, null)
        assertEquals(WarningStrength.CAUTION, loan.strength)
        assertTrue(loan.heading.contains("loan", ignoreCase = true))
        val marketing = SmartSpamEngine.assess("Telemarketing", false,
            CallerVerification.NOT_VERIFIED, null)
        assertEquals(WarningStrength.CAUTION, marketing.strength)
    }

    @Test fun explicitUserReportOverridesHeuristicsAndTrustOverrideIsSafe() {
        val reported = SmartSpamEngine.assess("Friend", true,
            CallerVerification.PASSED, SpamCategory.SUSPECTED_SCAM)
        assertEquals(WarningStrength.REPORTED, reported.strength)
        assertTrue(reported.explanation.contains("this phone"))
        val trusted = SmartSpamEngine.assess("Telemarketing", false,
            CallerVerification.FAILED, SpamCategory.TRUSTED)
        assertEquals(WarningStrength.NONE, trusted.strength)
    }
}
