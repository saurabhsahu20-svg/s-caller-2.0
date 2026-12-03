package com.scaller.premium.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactGroupingTest {
    @Test fun sameContactIdHasOnePeopleCardButOriginalNumbersRemainIntact() {
        val first = ContactEntry(42, "Abhijeet Sahu", "+91 81204 09010", null)
        val second = first.copy(number = "+91 88277 01749", phoneDataId = 202)
        val unrelated = ContactEntry(88, "Aasha", "+91 97552 29245", null)
        val raw = listOf(first, second, unrelated)
        val cards = distinctPeopleCards(raw)
        assertEquals(listOf(first, unrelated), cards)
        assertEquals(2, raw.count { it.id == first.id })
        assertEquals(setOf(first.number, second.number),
            raw.filter { it.id == first.id }.map { it.number }.toSet())
    }

    @Test fun sameDisplayNameOnDifferentContactsIsNotMergedOrDeleted() {
        val a = ContactEntry(100, "Abhijeet Sahu", "8120409010", null)
        val b = ContactEntry(200, "Abhijeet Sahu", "8827701749", null)
        assertEquals(listOf(a, b), distinctPeopleCards(listOf(a, b)))
    }

    @Test fun matchingSecondNumberCanRepresentSameContactWithoutDuplicatingPerson() {
        val primary = ContactEntry(7, "Name", "1111111", null)
        val matched = primary.copy(number = "2222222", phoneDataId = 17)
        val ranked = listOf(matched, primary, ContactEntry(8, "Other", "3333333", null))
        assertEquals(matched, distinctPeopleCards(ranked).first())
        assertTrue(ranked.size > distinctPeopleCards(ranked).size)
    }
}
