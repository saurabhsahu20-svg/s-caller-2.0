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
    }
}
