package com.scaller.premium.data

import android.provider.CallLog
import android.telecom.TelecomManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises Android's real PhoneNumberUtils formatter without dialing or reading contacts. */
@RunWith(AndroidJUnit4::class)
class HistoryNumberNormalizationTest {
    @Test fun indianLocalAndInternationalFormatsShareTheSameCanonicalNumber() {
        val expected = "+919123456789"
        assertEquals(expected, canonicalHistoryNumber("91234 56789", "IN"))
        assertEquals(expected, canonicalHistoryNumber("+91 91234 56789", "IN"))
        assertEquals(expected, canonicalHistoryNumber("9123456789", " in "))
    }

    @Test fun usLocalAndInternationalFormatsShareTheSameCanonicalNumber() {
        val expected = "+12025550179"
        assertEquals(expected, canonicalHistoryNumber("(202) 555-0179", "US"))
        assertEquals(expected, canonicalHistoryNumber("+1 202 555 0179", "US"))
        assertEquals(expected, canonicalHistoryNumber("2025550179", "us"))
    }

    @Test fun missingOrUnknownCountryDoesNotGuessLocalNumbers_butExplicitInternationalWorks() {
        for (country in listOf(null, "", "ZZ", "English", "USA")) {
            assertNull("Local number must not guess country $country", canonicalHistoryNumber("2025550179", country))
        }
        assertEquals("+12025550179", canonicalHistoryNumber("+1 (202) 555-0179", null))
        assertEquals("+919123456789", canonicalHistoryNumber("+91 91234 56789", "ZZ"))
    }

    @Test fun invalidPrivateServiceAndExtensionAddressesAreNeverCanonicalized() {
        for (number in listOf("", "Private caller", "Unknown", "-1", "123", "+", "++12025550179",
            "*123#", "2025550179;45", "2025550179,2", "tel:2025550179", "2025550179@host")) {
            assertNull(number, canonicalHistoryNumber(number, "US"))
        }
    }

    @Test fun privatePresentationCannotExposeAValidFormattedNumberAsAGroupKey() {
        val number = "+12025550179"
        val canonical = canonicalHistoryNumber(number, "US")
        assertEquals(number, canonical)
        for (presentation in listOf(TelecomManager.PRESENTATION_RESTRICTED,
            TelecomManager.PRESENTATION_UNKNOWN, TelecomManager.PRESENTATION_PAYPHONE)) {
            val record = RecentCall(900020001L, "Private fixture", number, CallLog.Calls.INCOMING_TYPE,
                1_700_000_000_000L, 0, presentation, canonical)
            assertNull(record.visibleNumberKey())
        }
    }
}
