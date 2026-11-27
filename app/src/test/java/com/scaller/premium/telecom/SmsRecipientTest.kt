package com.scaller.premium.telecom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Single-recipient boundary regressions; no Android Uri stubs are involved. */
class SmsRecipientTest {
    @Test fun formattedNumbersRetainTheirActualAddress() {
        assertEquals("+919876543210", normalizeSmsRecipient(" +91 (98765) 43210 "))
        assertEquals("02071234567", normalizeSmsRecipient("020-7123-4567"))
        assertEquals("12345", normalizeSmsRecipient("12345"))
        assertEquals("00123456789", normalizeSmsRecipient("00 123.456.789"))
    }

    @Test fun unicodeDecimalDigitsAndPhoneDisplaySpacesAreNormalized() {
        assertEquals("+919876543210", normalizeSmsRecipient("+९१\u00a0९८७६५\u202f४३२१०"))
    }

    @Test fun anotherRecipientOrUriPayloadCannotBeSmuggledThroughFormatting() {
        listOf(
            "12345,67890", "12345;67890", "12345?body=unexpected", "12345#fragment",
            "12345%3B67890", "12345&address=67890", "smsto:12345", "12345/67890",
            "12345\n67890", "12345\r67890", "12345\t67890",
        ).forEach { value ->
            assertThrows("Must reject a non-single recipient", IllegalArgumentException::class.java) {
                normalizeSmsRecipient(value)
            }
        }
    }

    @Test fun hiddenCallersAndInvalidServiceAddressesDoNotOpenABlankComposer() {
        listOf("", "   ", "-1", "-2", "-3", "Private caller", "Unknown", "*123#", "+", "( )", "++12345", "123+45").forEach { value ->
            assertThrows(IllegalArgumentException::class.java) { normalizeSmsRecipient(value) }
        }
    }

    @Test fun oversizedProviderValuesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { normalizeSmsRecipient("1".repeat(129)) }
    }
}
