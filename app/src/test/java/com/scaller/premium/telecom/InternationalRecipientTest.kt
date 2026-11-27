package com.scaller.premium.telecom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class InternationalRecipientTest {
    @Test fun explicitCountryCodeIsPreservedAndDisplayFormattingRemoved() {
        assertEquals("+15551230001", normalizeInternationalRecipient("+1 (555) 123-0001"))
        assertEquals("+15551230001", normalizeInternationalRecipient("+١ (٥٥٥) ١٢٣-٠٠٠١"))
    }

    @Test fun localNumbersAndTrunkPrefixesAreNeverGuessed() {
        listOf("5551230001", "0015551230001", "+0015551230001", "0123456789").forEach { number ->
            assertThrows(IllegalArgumentException::class.java) { normalizeInternationalRecipient(number) }
        }
    }

    @Test fun serviceCodesMultipleRecipientsAndInjectedLinksAreRejected() {
        listOf("", "-1", "+15551230001;15551230002", "+15551230001?text=hello", "+15551230001#profile", "tel:+15551230001", "+*123#", "+1555123000112345", "+123").forEach { number ->
            assertThrows(IllegalArgumentException::class.java) { normalizeInternationalRecipient(number) }
        }
    }
}
