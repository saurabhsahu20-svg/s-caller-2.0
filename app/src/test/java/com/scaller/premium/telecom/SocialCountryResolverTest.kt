package com.scaller.premium.telecom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialCountryResolverTest {
    @Test fun indiaAutoAdds91ForTenDigitMobileAndTrunkZero() {
        assertEquals("+918085808586", SocialCountryResolver.resolve("8085808586", "IN"))
        assertEquals("+918085808586", SocialCountryResolver.resolve("08085808586", "IN"))
        assertEquals("+918085808586", SocialCountryResolver.resolve("91 8085808586", "IN"))
        assertEquals("+918085808586", SocialCountryResolver.resolve("+91 80858 08586", "IN"))
    }

    @Test fun countryOfActiveSimFormatsOtherCountriesAndTrunkPrefixes() {
        assertEquals("+447911123456", SocialCountryResolver.resolve("07911 123456", "GB"))
        assertEquals("+14155552671", SocialCountryResolver.resolve("(415) 555-2671", "US"))
        assertEquals("+971501234567", SocialCountryResolver.resolve("050 123 4567", "AE"))
    }

    @Test fun explicitInternationalCountryAlwaysOverridesIndianSim() {
        assertEquals("+447911123456", SocialCountryResolver.resolve("+44 7911 123456", "IN"))
        assertEquals("+447911123456", SocialCountryResolver.resolve("+44 7911 123456", null))
        assertEquals("+14155552671", SocialCountryResolver.resolve("+1 (415) 555-2671", "IN"))
    }

    @Test fun unknownRegionDoesNotGuessForeignOrIndianRecipient() {
        assertThrows(IllegalArgumentException::class.java) {
            SocialCountryResolver.resolve("8085808586", null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SocialCountryResolver.resolve("8085808586", "ZZ")
        }
        // Without a country, guessing from the digit pattern could target a
        // different real country. A verified SIM country is mandatory.
    }

    @Test fun refuseInvalidServiceNumbersExtensionsAndMultipleRecipients() {
        listOf("", "123", "010", "8085808586;919999999999",
            "8085808586?text=hi", "tel:8085808586", "8085808586#",
            "+000918085808586", "+918085808586;123").forEach { raw ->
            assertThrows("Input $raw must not become a chat destination",
                IllegalArgumentException::class.java) {
                SocialCountryResolver.resolve(raw, "IN")
            }
        }
    }

    @Test fun allCountriesAreAvailableForRareAmbiguousNumbers() {
        assertTrue(SocialCountryResolver.availableCountries()
            .any { it.first == "IN" && it.second.contains("+91") })
        assertTrue(SocialCountryResolver.availableCountries()
            .any { it.first == "GB" && it.second.contains("+44") })
    }
}
