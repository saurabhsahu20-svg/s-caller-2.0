package com.scaller.premium.data

import android.provider.CallLog
import android.telecom.TelecomManager
import org.junit.Assert.*
import org.junit.Test

class CallHistoryTest {
    private fun call(id: Long, number: String, type: Int = CallLog.Calls.INCOMING_TYPE,
        presentation: Int = TelecomManager.PRESENTATION_ALLOWED, time: Long = 1_700_000_000_000L,
        duration: Long = 61) = RecentCall(id, "Test contact", number, type, time, duration, presentation)

    @Test fun formattingAndUnicodeDigitsMatch_butCountryPrefixesAndEveryDigitMatter() {
        val selected = call(1, "+1 (555) 123-0001")
        val calls = listOf(selected, call(2, "+١٥٥٥١٢٣٠٠٠١"), call(3, "15551230001"),
            call(4, "+44 555 123 0001"), call(5, "+1 555 123 0002"))
        assertEquals(listOf(1L, 2L), historyForRecord(calls, selected).map { it.id })
    }

    @Test fun withheldEntriesAndLegacyUnknownNumbersNeverBecomeACombinedPerson() {
        val hidden = call(1, "5551230001", presentation = TelecomManager.PRESENTATION_RESTRICTED)
        val unknown = call(2, "-1")
        val calls = listOf(hidden, unknown, call(3, ""), call(4, "-1"), call(5, "5551230001"))
        assertEquals(listOf(1L), historyForRecord(calls, hidden).map { it.id })
        assertEquals(listOf(2L), historyForRecord(calls, unknown).map { it.id })
    }

    @Test fun extensionsLinksAndMultipleRecipientsAreNotMergedWithAnOrdinaryNumber() {
        listOf("5551230001;45", "5551230001,2", "tel:5551230001", "5551230001@host", "*123#", "+", "1+2")
            .forEach { assertNull(it, historyNumberKey(it)) }
    }

    @Test fun filtersCountTheirActualType_andAllRetainsDeclinedOrBlockedRecords() {
        val calls = listOf(call(1, "111", CallLog.Calls.INCOMING_TYPE), call(2, "222", CallLog.Calls.OUTGOING_TYPE),
            call(3, "333", CallLog.Calls.MISSED_TYPE), call(4, "444", CallLog.Calls.REJECTED_TYPE), call(5, "555", CallLog.Calls.BLOCKED_TYPE))
        assertEquals(CallHistoryCounts(5, 1, 1, 1), callHistoryCounts(calls))
        assertEquals(2, callHistoryCounts(calls).other)
        assertEquals(listOf(3L), filterCallHistory(calls, CallHistoryFilter.MISSED).map { it.id })
        assertEquals(calls, filterCallHistory(calls, CallHistoryFilter.ALL))
    }

    @Test fun derivedEndUsesMilliseconds_andDoesNotInventUnknownOrOverflowingValues() {
        assertEquals(1_700_000_061_000L, approximateCallEnd(call(1, "111")))
        assertNull(approximateCallEnd(call(2, "111", duration = 0)))
        assertNull(approximateCallEnd(call(3, "111", duration = -1)))
        assertNull(approximateCallEnd(call(4, "111", time = 0)))
        assertNull(approximateCallEnd(call(5, "111", time = Long.MAX_VALUE)))
        assertNull(approximateCallEnd(call(6, "111", duration = Long.MAX_VALUE)))
    }

    @Test fun durationsDoNotWrapAtOneHour() {
        assertEquals("0s", formatRecordedDuration(0))
        assertEquals("1m 1s", formatRecordedDuration(61))
        assertEquals("25h 1m 1s", formatRecordedDuration(90_061))
        assertEquals("Not recorded", formatRecordedDuration(-1))
    }

    @Test fun selectionExportsOnlySelectedVisibleNumbers_withoutNamesAndDuplicates() {
        val calls = listOf(call(1, "+1 (555) 123-0001"), call(2, "+15551230001"), call(3, "5551230002"),
            call(4, "5551230003", presentation = TelecomManager.PRESENTATION_RESTRICTED), call(5, "-1"))
        assertEquals(listOf("+15551230001"), selectedHistoryNumbers(calls, setOf(1, 2, 4, 5)))
    }
}
