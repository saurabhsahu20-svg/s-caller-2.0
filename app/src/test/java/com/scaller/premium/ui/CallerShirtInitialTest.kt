package com.scaller.premium.ui

import com.scaller.premium.telecom.CallInfo
import com.scaller.premium.telecom.CallStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class CallerShirtInitialTest {
    private fun info(name: String, number: String = "+918085808586", savedName: String? = null) =
        CallInfo("test-id", name, number, state = CallStatus.RINGING,
            savedContactName = savedName)

    @Test fun englishSavedContactNamesUseOnlyTheirFirstLetter() {
        assertEquals("A", callerShirtInitial(info("Aman", savedName = "Aman")))
        assertEquals("B", callerShirtInitial(info("Bhoomi", savedName = "Bhoomi")))
        assertEquals("K", callerShirtInitial(info("Kailash", savedName = "Kailash")))
        assertEquals("Z", callerShirtInitial(info("Zoya", savedName = "Zoya")))
        assertEquals("S", callerShirtInitial(info("   saurabh", savedName = "   saurabh")))
    }

    @Test fun unsavedPhoneNumbersAndPrivateCallersNeverInventAnIdentity() {
        assertEquals("?", callerShirtInitial(info("+918085808586")))
        assertEquals("?", callerShirtInitial(info("Unknown caller")))
        assertEquals("?", callerShirtInitial(info("Private caller", number = "")))
        assertEquals("?", callerShirtInitial(info("Anonymous", number = "")))
    }

    @Test fun networkSuppliedNameUsesInitialButIsNotAConfirmedSavedContact() {
        assertEquals("R", callerShirtInitial(info("Rahul Support")))
    }

    @Test fun commonHindiNamesProduceReadableAtoZTshirtInitials() {
        assertEquals("S", callerShirtInitial(info("सौरभ", savedName = "सौरभ")))
        assertEquals("R", callerShirtInitial(info("राधा", savedName = "राधा")))
        assertEquals("M", callerShirtInitial(info("मोहित", savedName = "मोहित")))
    }

    @Test fun differentNamesDoNotReuseAnOldTshirtLetter() {
        assertEquals("J", callerShirtInitial(info("Jatin", savedName = "Jatin")))
        assertEquals("P", callerShirtInitial(info("Priya", savedName = "Priya")))
    }

    @Test fun namedStylesUseTheGivenNameInEitherScript() {
        for (name in listOf("Ananya Sahu", "Dr. Priya", "अनन्या", "श्रीमती प्रिया")) {
            assertEquals(CallerPortraitStyle.LAVENDER, callerPortraitStyle(callerGivenName(info(name, savedName = name))))
        }
        for (name in listOf("KABIR", "कबीर", "Saurabh Sahu", "सौरभ")) {
            assertEquals(CallerPortraitStyle.BEANIE, callerPortraitStyle(callerGivenName(info(name, savedName = name))))
        }
        assertEquals("P", callerShirtInitial(info("Dr. Priya", savedName = "Dr. Priya")))
    }

    @Test fun ambiguousOrUnidentifiedCallersKeepTheClassicPortrait() {
        for (name in listOf("Kiran", "किरण", "Noor", "Office Ananya", "Unknown caller", "+919876543210")) {
            assertEquals(CallerPortraitStyle.CLASSIC, callerPortraitStyle(callerGivenName(info(name, savedName = name))))
        }
        assertEquals(CallerPortraitStyle.CLASSIC, callerPortraitStyle(callerGivenName(info("Ananya"))))
        assertEquals(CallerPortraitStyle.LAVENDER, callerPortraitStyle(callerGivenName(info("Ananya").copy(networkCallerName = true))))
    }
}
