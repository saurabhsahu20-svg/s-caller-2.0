package com.scaller.premium.data

import org.junit.Assert.*
import org.junit.Test

class DialerSearchTest {
    private val contacts = listOf(
        ContactEntry(1, "Alice Sample", "+1 (555) 123-0001", null),
        ContactEntry(2, "Bob Example", "+44 7700 900002", null),
        ContactEntry(3, "José Sample", "5551230003", null),
    )

    @Test fun numericSearchMatchesFormattedNumbersWithoutChangingTheirRecipient() {
        assertEquals(setOf(1L, 3L), dialerContactMatches(contacts, "555123").map { it.id }.toSet())
        assertEquals("+1 (555) 123-0001", dialerContactMatches(contacts, "15551230001").first().number)
    }

    @Test fun standardT9FindsSavedNamesIncludingAccentedLatinLetters() {
        assertEquals("25423726753", keypadNameDigits("Alice Sample"))
        assertEquals(listOf(1L), dialerContactMatches(contacts, "25423").map { it.id })
        assertEquals(listOf(3L), dialerContactMatches(contacts, "5673").map { it.id })
    }

    @Test fun emptySingleDigitAndServiceCodeInputDoNotFloodContactMatches() {
        listOf("", "+", "1", "*123#", "555;123").forEach { assertTrue(dialerContactMatches(contacts, it).isEmpty()) }
    }

    @Test fun exactNumberRanksAheadOfPartialNameMatches() {
        val entries = listOf(ContactEntry(1, "Alice", "9999", null), ContactEntry(2, "Other", "25423", null))
        assertEquals(listOf(2L, 1L), dialerContactMatches(entries, "25423").map { it.id })
    }

    @Test fun progressiveNameSearchNarrowsImmediately_andRanksExactThenPrefixes() {
        val entries = listOf(
            ContactEntry(1, "Prasad", "101", null),
            ContactEntry(2, "Sandeep", "102", null),
            ContactEntry(3, "Saurabh Sahu", "103", null),
            ContactEntry(4, "Riya Saurav", "104", null),
            ContactEntry(5, "Sa", "105", null),
        )
        assertEquals(listOf(5L, 2L, 3L, 4L, 1L), searchContactEntries(entries, "sa").map { it.id })
        assertEquals(listOf(3L, 4L), searchContactEntries(entries, "sau").map { it.id })
        assertEquals(listOf(3L, 4L), searchContactEntries(entries, "SAU").map { it.id })
        assertEquals(listOf(3L), searchContactEntries(entries, "saurabh").map { it.id })
        assertEquals(entries, searchContactEntries(entries, "   "))
    }

    @Test fun spacedNameTokensAndNumberTokensMustAllMatch_theSameContact() {
        assertTrue(matchesContactQuery("Saurabh Sahu", "+91 9009 123001", "  SAU\t SAH  "))
        assertTrue(matchesContactQuery("Saurabh Sahu", "+91 9009 123001", "sah  sau"))
        assertTrue(matchesContactQuery("Saurabh Sahu", "+91 9009 123001", "sau ३००१"))
        assertTrue(matchesContactQuery("Saurabh Sahu", "+91 9009 123001", "sau +९१ (९००९)"))
        assertTrue(matchesContactQuery("Saurabh Sahu", "+91 9009 123001", "sau\u00a0sah"))
        assertFalse(matchesContactQuery("Saurabh Sahu", "+91 9009 123001", "sau patel"))
        assertFalse(matchesContactQuery("Sandeep Sahu", "+91 9009 123001", "sau 3001"))
    }

    @Test fun formattedUnicodeNumberQueriesPreserveRecipients_andPreferExactOrPrefix() {
        val entries = listOf(
            ContactEntry(1, "Contains", "00 9009 77", null),
            ContactEntry(2, "Prefix", "९००९ 1234", null),
            ContactEntry(3, "Exact", "9009", null),
        )
        assertEquals(listOf(3L, 2L, 1L), searchContactEntries(entries, "९००९").map { it.id })
        assertTrue(matchesContactQuery("Saurabh", "+91 9009 123001", "+९१ (९००९) १२३-००१"))
        assertEquals("९००९ 1234", searchContactEntries(entries, "9009 1234").single().number)
        assertEquals(listOf(3L, 2L, 1L), searchContactEntries(entries, "９００９").map { it.id })
    }

    @Test fun sharedSearchKeepsT9_andServiceCodesNeverBecomeSavedRecipients() {
        assertEquals(listOf(1L), searchContactEntries(contacts, "25423").map { it.id })
        assertTrue(matchesContactQuery("José Sample", "5551230003", "5673"))
        listOf("*123#", "555;123", "555,123", "#31#+1555").forEach {
            assertTrue(it, dialerContactMatches(contacts, it).isEmpty())
            assertTrue(it, searchContactEntries(contacts, it).isEmpty())
        }
        listOf("++1555", "1555N123", "tel:1555").forEach { assertTrue(it, dialerContactMatches(contacts, it).isEmpty()) }
    }

    @Test fun messagingShortcutsRejectIncompleteAndUnsafeInput() {
        listOf("", "+", "12", "*123#", "123,456", "123?body=hello").forEach { assertFalse(it, keypadMessageReady(it)) }
        assertTrue(keypadMessageReady("123"))
        assertTrue(keypadMessageReady("+1 (555) 123-0001"))
        assertFalse(keypadSocialReady("12345"))
        assertFalse(keypadSocialReady("+0123456"))
        assertTrue(keypadSocialReady("5551230001"))
    }

    @Test fun callAvailabilityKeepsShortEmergencyAndServiceNumbersPossible() {
        assertFalse(keypadCallReady("+"))
        assertFalse(keypadCallReady("https://example.test"))
        assertTrue(keypadCallReady("112"))
        assertTrue(keypadCallReady("*123#"))
        assertTrue(keypadCallReady("+९१ (९००९) १२३-००१"))
        listOf("++112", "12N34", "123,", "12+34", "-1").forEach { assertFalse(it, keypadCallReady(it)) }
    }
}
