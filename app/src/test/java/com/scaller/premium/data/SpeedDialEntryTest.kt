package com.scaller.premium.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SpeedDialEntryTest {
    @Test fun keepsEveryDigitCountryPrefixAndLeadingZeroWhileRemovingOnlyDisplayFormatting() {
        assertEquals(SpeedDialEntry("Home", "+910012345678"), validatedSpeedDialEntry(" Home ", " +९१ (००) १२३४-५६७८ "))
        assertEquals(SpeedDialEntry("0012025550101", "0012025550101"), validatedSpeedDialEntry(" ", "001 202 555 0101"))
    }

    @Test fun invalidRecipientsCannotBeStrippedIntoAnotherDialableNumber() {
        listOf("", "-1", "-2", "-3", "tel:+12025550101", "+12025550101,+12025550102", "555;123", "555#123", "*123#", "555ext123", "55+51", "++555", "555?body=hello").forEach { number ->
            assertThrows("Rejected $number", IllegalArgumentException::class.java) { validatedSpeedDialEntry("Person", number) }
        }
    }

    @Test fun oversizedAddressIsRejectedRatherThanTruncated() {
        assertThrows(IllegalArgumentException::class.java) { validatedSpeedDialEntry("Person", "1".repeat(101)) }
        assertEquals("1".repeat(100), validatedSpeedDialEntry("Person", "1".repeat(100)).number)
    }

    @Test fun unicodeNamesAndDelimiterCharactersRoundTripWithExactNumber() {
        val original = SpeedDialEntry("घर: Family 😃\nWork:desk", "+910012345678")
        assertEquals(original, decodeSpeedDialEntry(encodeSpeedDialEntry(original)))
    }

    @Test fun malformedOrUnsupportedStoredDataFailsClosed() {
        listOf(null, "", "v2:4:Home3:123", "v1:4:Hom", "v1:0:3:123", "v1:-1:A3:123", "v1:999999:A3:123", "v1:4:Home3:123extra", "v1:4:Home5:12+34", "v1:4:Home6:12 345").forEach { value ->
            assertNull("Rejected $value", decodeSpeedDialEntry(value))
        }
    }

    @Test fun namesMayChangeWithoutChangingSavedRecipient() {
        val number = "+12025550108"
        val first = decodeSpeedDialEntry(encodeSpeedDialEntry(SpeedDialEntry("First name", number)))
        val second = decodeSpeedDialEntry(encodeSpeedDialEntry(SpeedDialEntry("Changed name", number)))
        assertEquals(first?.number, second?.number)
        assertEquals(2..9, SPEED_DIAL_SLOTS)
    }
}
