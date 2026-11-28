package com.scaller.premium.data

import org.junit.Assert.*
import org.junit.Test

class NumberActionsTest {
    @Test fun clipboardKeepsTheFullReviewableDraft() {
        val original = "+९१ (०१२) ३४५-६७८९"
        assertEquals(original, clipboardNumberDraft("  $original\n"))
        assertEquals("00123", clipboardNumberDraft("00123"))
        assertEquals("**21*+15551230001#", clipboardNumberDraft("**21*+15551230001#"))
    }

    @Test fun clipboardRejectsMultipleRecipientsLinksAndLetters_withoutExtractingDigits() {
        for (invalid in listOf("123\n456", "123\t456", "Call 12345", "tel:+15551230001", "https://example.com/123", "", "1".repeat(101), "-1", "123N456")) {
            assertTrue(invalid, runCatching { clipboardNumberDraft(invalid) }.isFailure)
        }
    }

    @Test fun savingPreservesCountryCodeAndLeadingZeros() {
        assertEquals("+910123456789", numberForContact("+९१ (०१२) ३४५-६७८९"))
        assertEquals("0012345", numberForContact("00 123-45"))
        assertTrue(canSavePhoneNumber("+1 555 123 0001"))
    }

    @Test fun contactSavingRejectsUnsupportedPayloads_beforeOpeningEditor() {
        for (invalid in listOf("*123#", "123,456", "123;456", "123?body=x", "123N456", "-2", "", "12+34")) {
            assertFalse(invalid, canSavePhoneNumber(invalid))
            assertTrue(invalid, runCatching { numberForContact(invalid) }.isFailure)
        }
    }
}
