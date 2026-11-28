package com.scaller.premium.telecom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Destination-preservation checks; these never call Android Telecom. */
class OutgoingNumberTest {
    @Test fun formattingDoesNotChangeTheDestinationOrLeadingZeroes() {
        assertEquals("+919876543210", normalizeOutgoingNumber(" +91 (98765) 43210 "))
        assertEquals("02071234567", normalizeOutgoingNumber("020-7123-4567"))
        assertEquals("00123456789", normalizeOutgoingNumber("00 123.456.789"))
        assertEquals("112", normalizeOutgoingNumber("112"))
        assertEquals("911", normalizeOutgoingNumber("911"))
        assertEquals("1", normalizeOutgoingNumber("1"))
    }

    @Test fun decimalDigitsIncludingSupplementaryUnicodeAreNormalized() {
        assertEquals("+919876543210", normalizeOutgoingNumber("+९१\u00a0९८७६५\u202f४३२१०"))
        assertEquals("123456", normalizeOutgoingNumber("١٢٣４５６"))
        assertEquals("123", normalizeOutgoingNumber("\uD835\uDFCF\uD835\uDFD0\uD835\uDFD1"))
    }

    @Test fun serviceCodesAndInternationalParametersRemainIntact() {
        listOf("*123#", "*#06#", "#31#+441234567890", "*31#02071234567", "**21*+441234567890#", "##002#")
            .forEach { assertEquals(it, normalizeOutgoingNumber(it)) }
    }

    @Test fun pausesAndWaitsRetainTheExactDtmfSequence() {
        assertEquals("+441234567890,,123;45#", normalizeOutgoingNumber("+44 1234 567890,,123;45#"))
        assertEquals("123,;*9#", normalizeOutgoingNumber("123,;*9#"))
        assertEquals("123;#", normalizeOutgoingNumber("123;#"))
    }

    @Test fun textIsRejectedInsteadOfSilentlyBecomingAnotherNumber() {
        listOf("1-800-FLOWERS", "123N456", "123x45", "tel:12345", "12345?x=9", "123%2345",
            "123/456", "123\\456", "123&456", "123@456", "\n123", "123\r", "123\t456",
            "123\u200b456", "123\u202e456", "12²34", "Private caller", "Unknown")
            .forEach(::assertInvalid)
    }

    @Test fun malformedNetworkAndPostDialStructuresDoNotReachTelecom() {
        listOf("", " ", "()", "+", "*#", "-1", " -2 ", "-3", "++123", "12+34", "+*123#",
            "*+123#", "123+", "123*+45", "#31#++123", ",123", ";123", "*#;123", "123,", "123;;",
            "123,+456", "123;45+6", "123,45;")
            .forEach(::assertInvalid)
    }

    @Test fun oversizedInputsAreRejectedWithoutTruncatingTheNumber() {
        assertEquals("1".repeat(128), normalizeOutgoingNumber("1".repeat(128)))
        assertInvalid("1".repeat(129))
    }

    private fun assertInvalid(value: String) {
        assertThrows("Must reject $value", IllegalArgumentException::class.java) { normalizeOutgoingNumber(value) }
    }
}
