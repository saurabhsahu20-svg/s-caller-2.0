package com.scaller.premium.data

/**
 * Android's Phone table has one row for EACH NUMBER, but all numbers belonging to
 * a single saved aggregate share CONTACT_ID. A people list must show one person
 * card per aggregate ID, without altering/deleting the original phone rows.
 *
 * For search results, the first (best-ranked) matching number becomes the
 * representative. Other numbers remain accessible through Contact Details.
 * Contacts with identical names but DIFFERENT IDs are not merged silently.
 */
fun distinctPeopleCards(numberRows: List<ContactEntry>): List<ContactEntry> =
    numberRows.distinctBy { it.id }
