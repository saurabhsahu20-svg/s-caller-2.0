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
}
