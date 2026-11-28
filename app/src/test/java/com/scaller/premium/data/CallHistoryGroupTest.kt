package com.scaller.premium.data

import android.provider.CallLog
import android.telecom.TelecomManager
import org.junit.Assert.*
import org.junit.Test

class CallHistoryGroupTest {
    private fun call(id: Long, number: String, type: Int = CallLog.Calls.INCOMING_TYPE,
        time: Long = id * 86_400_000L, name: String = "Fixture person",
        presentation: Int = TelecomManager.PRESENTATION_ALLOWED, canonical: String? = null) =
        RecentCall(id, name, number, type, time, 12L + id, presentation, canonical)

    @Test fun interleavedDatesAndTypesJoinOneNumber_andGroupsFollowTheirLatestRecord() {
        val first = call(1, "+1 (202) 555-0177")
        val second = call(2, "+12025550178", CallLog.Calls.OUTGOING_TYPE)
        val third = call(3, "+12025550177", CallLog.Calls.MISSED_TYPE)
        val fourth = call(4, "+12025550177", CallLog.Calls.OUTGOING_TYPE)
        val fifth = call(5, "+12025550178")
        val groups = groupCallHistory(listOf(first, second, third, fourth, fifth))

        assertEquals(listOf(listOf(5L, 2L), listOf(4L, 3L, 1L)), groups.map { it.ids })
        assertEquals(fifth, groups.first().latest)
        assertEquals(listOf(fourth, third, first), groups.last().records)
        assertEquals(CallHistoryCounts(3, 1, 1, 1), groups.last().counts)
    }

    @Test fun equalTimestampsUseDescendingId_forRecordsAndGroups() {
        val input = listOf(call(4, "2025550177", time = 800), call(10, "2025550177", time = 100),
            call(7, "2025550178", time = 800), call(9, "2025550177", time = 800))
        val original = input.toList()
        val groups = groupCallHistory(input)

        assertEquals(listOf(listOf(9L, 4L, 10L), listOf(7L)), groups.map { it.ids })
        assertEquals(9L, groups.first().latest.id)
        assertEquals("Grouping must not reorder the caller's list", original, input)
    }

    @Test fun privateAndInvalidRecordsStayIndividual_evenWithMatchingNamesOrCanonicalValues() {
        val number = "+12025550177"
        val calls = listOf(
            call(1, number, presentation = TelecomManager.PRESENTATION_RESTRICTED, canonical = number),
            call(2, number, presentation = TelecomManager.PRESENTATION_UNKNOWN, canonical = number),
            call(3, "-1", canonical = number), call(4, "-1", canonical = number),
            call(5, ""), call(6, "2025550177;45"), call(7, "2025550177;45"),
            call(8, number), call(9, number),
        )
        val groups = groupCallHistory(calls)

        assertEquals(8, groups.size)
        assertEquals(listOf(9L, 8L), groups.first().ids)
        assertTrue(groups.drop(1).all { it.records.size == 1 })
        assertEquals(groups.size, groups.map { it.key }.distinct().size)
        assertTrue(calls.take(7).all { it.visibleNumberKey() == null })
    }

    @Test fun identicalNamesAndMatchingSuffixesDoNotCombineDifferentNumbers() {
        val groups = groupCallHistory(listOf(call(1, "+12025550177"), call(2, "+442025550177"),
            call(3, "+12025550178"), call(4, "2025550177")))

        assertEquals(4, groups.size)
        assertTrue(groups.all { it.records.size == 1 })
        assertEquals(4, groups.map { it.key }.distinct().size)
    }

    @Test fun allTypesAreRetained_andCountsDistinguishMissedFromDeclinedOrBlocked() {
        val types = listOf(CallLog.Calls.INCOMING_TYPE, CallLog.Calls.OUTGOING_TYPE, CallLog.Calls.MISSED_TYPE,
            CallLog.Calls.REJECTED_TYPE, CallLog.Calls.BLOCKED_TYPE)
        val group = groupCallHistory(types.mapIndexed { index, type -> call(index + 1L, "+12025550177", type) }).single()

        assertEquals(CallHistoryCounts(5, 1, 1, 1), group.counts)
        assertEquals(2, group.counts.other)
        assertEquals(types.reversed(), group.records.map { it.type })
    }

    @Test fun validatedCanonicalNumberBridgesCountryFormats_withoutGuessingUnnormalizedNumbers() {
        val calls = listOf(call(1, "(202) 555-0177", canonical = "+12025550177"),
            call(2, "+1 202 555 0177"), call(3, "+44 202 555 0177", canonical = "+442025550177"),
            call(4, "2025550177"))
        val groups = groupCallHistory(calls)

        assertEquals(listOf(listOf(4L), listOf(3L), listOf(2L, 1L)), groups.map { it.ids })
        assertEquals(listOf(1L, 2L), historyForRecord(calls, calls.first()).map { it.id })
    }

    @Test fun malformedCanonicalValuesFallBackToTheExactVisibleNumber() {
        for (canonical in listOf("2025550177", "+012345", "+1", "+1234567890123456", "tel:+12025550177")) {
            val record = call(1, "202 555 0177", canonical = canonical)
            assertEquals("2025550177", record.visibleNumberKey())
            assertEquals(2, groupCallHistory(listOf(record, call(2, "+12025550177"))).size)
        }
    }

    @Test fun emptyHistoryHasNoGroups_andAnEmptyGroupCannotClaimALatestCall() {
        assertTrue(groupCallHistory(emptyList()).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { CallHistoryGroup("empty", emptyList()) }
    }
}
