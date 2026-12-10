package com.scaller.premium.data

import android.provider.CallLog
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class CallHistoryTimelineTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, hour: Int) =
        ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun record(id: Long, timestamp: Long, sim: String?) = RecentCall(
        id = id, name = "Example caller", number = "+911234567890",
        type = CallLog.Calls.OUTGOING_TYPE, timestamp = timestamp,
        durationSeconds = 25L, phoneAccountId = sim,
    )

    @Test fun groupsAllCallsByActualLocalCalendarDayWithoutLosingEvents() {
        val calls = listOf(
            record(3, at(1, 23), "sim-A"),
            record(1, at(2, 8), "sim-A"),
            record(2, at(2, 18), "sim-B"),
            record(4, at(1, 8), null),
        )
        val groups = historyByCalendarDay(calls, zone)
        assertEquals(2, groups.size)
        assertEquals(LocalDate.of(2026, 12, 2), groups[0].date)
        assertEquals(listOf(2L, 1L), groups[0].records.map { it.id })
        assertEquals(listOf(3L, 4L), groups[1].records.map { it.id })
    }

    @Test fun simFilterUsesActualAccountIdAndNeverGuessesFromNumber() {
        val calls = listOf(record(1, at(2, 12), "sim-A"), record(2, at(2, 10), "sim-B"),
            record(3, at(1, 10), null))
        assertEquals(calls, filterHistoryByPhoneAccount(calls, null))
        assertEquals(listOf(2L), filterHistoryByPhoneAccount(calls, "sim-B").map { it.id })
        assertEquals(emptyList<RecentCall>(), filterHistoryByPhoneAccount(calls, "missing"))
    }

    @Test fun todayYesterdayLabelsAreCalendarCorrect() {
        val today = LocalDate.of(2026, 12, 2)
        assertEquals("Today", callHistoryDayLabel(today, today, Locale.ENGLISH))
        assertEquals("Yesterday", callHistoryDayLabel(today.minusDays(1), today, Locale.ENGLISH))
        assertEquals("Monday, 30 Nov", callHistoryDayLabel(today.minusDays(2), today, Locale.ENGLISH))
        assertEquals("Date unavailable", callHistoryDayLabel(null, today, Locale.ENGLISH))
    }
}
