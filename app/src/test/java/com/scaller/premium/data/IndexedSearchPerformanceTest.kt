package com.scaller.premium.data

import android.provider.CallLog
import android.telecom.TelecomManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IndexedSearchPerformanceTest {
    @Test fun cachedNameNumberAndT9ResultsMatchExistingSearchExactly() {
        val entries = listOf(
            ContactEntry(1, "Saurabh Sahu", "+91 9009 123001", null),
            ContactEntry(2, "Saurabh Mam", "९००९ १२३००२", null),
            ContactEntry(3, "José Sample", "+1 (555) 123-0003", null),
            ContactEntry(4, "Aparna Principal", "12025550188", null),
            ContactEntry(5, "Safe", "25423", null),
        )
        val index = IndexedContactDirectory.build(entries)
        for (text in listOf("", " ", "sau", "SAU", "Saurabh Sah", "mam", "5673",
                "+९१ (९००९)", "9009", "25423", "1202", "sau 3001", "*123#", "9009;3")) {
            assertEquals("Contact ranking changed for $text",
                searchContactEntries(entries, text), index.search(text))
        }
        for (digits in listOf("", "+", "1", "25423", "9009", "5673", "*123#", "+91 9009")) {
            assertEquals("Keypad match changed for $digits",
                dialerContactMatches(entries, digits), index.keypad(digits))
        }
        assertEquals(entries, index.search(""))
    }

    @Test fun threeThousandCallsRetainExactPrivateAndCountryNumberGrouping() {
        val records = (1L..3_200L).map { id ->
            val visible = id % 113L != 0L
            val number = "+91 9009 " + (100_000 + id % 75L).toString()
            RecentCall(id, if (id % 2L == 0L) "Aparna Caller" else "Saurabh Sahu",
                number, if (id % 5L == 0L) CallLog.Calls.MISSED_TYPE else CallLog.Calls.INCOMING_TYPE,
                id * 1_000L, 20L,
                if (visible) TelecomManager.PRESENTATION_ALLOWED else TelecomManager.PRESENTATION_RESTRICTED)
        }
        val expected = groupCallHistory(records)
        val index = IndexedCallHistory.build(records)
        assertEquals(expected, index.groups)
        assertTrue(index.byNumber.size <= expected.size)
        val exclude = expected.mapNotNull { it.latest.visibleNumberKey() }.take(5).toSet()
        for (query in listOf("", "Aparna", "sahu", "9009", "10000", "27276", "nonsense")) {
            val plain = expected.filter { group ->
                group.latest.visibleNumberKey() !in exclude &&
                    group.records.any { matchesContactQuery(it.name, it.number, query) }
            }
            assertEquals("Call-log matching changed for $query", plain, index.search(query, exclude))
        }
        val biggest = index.groups.maxByOrNull { it.records.size }!!
        assertEquals(biggest.records.map { it.id }, biggest.ids)
        assertEquals(biggest.records.size, biggest.counts.total)
    }
}
