package com.scaller.premium.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Date sections are local calendar days, not rolling 24-hour intervals. */
data class CallHistoryDay(val date: LocalDate?, val records: List<RecentCall>)

fun historyByCalendarDay(
    calls: List<RecentCall>,
    zone: ZoneId = ZoneId.systemDefault(),
): List<CallHistoryDay> {
    val newestFirst = calls.sortedWith(compareByDescending<RecentCall> { it.timestamp }.thenByDescending { it.id })
    val days = linkedMapOf<LocalDate?, MutableList<RecentCall>>()
    newestFirst.forEach { entry ->
        val day = entry.timestamp.takeIf { it > 0L }?.let {
            Instant.ofEpochMilli(it).atZone(zone).toLocalDate()
        }
        days.getOrPut(day) { mutableListOf() }.add(entry)
    }
    return days.map { (day, entries) -> CallHistoryDay(day, entries) }
}

/** Use real CallLog account IDs rather than guessing SIM from the call number. */
fun filterHistoryByPhoneAccount(calls: List<RecentCall>, accountId: String?): List<RecentCall> =
    if (accountId == null) calls else calls.filter { it.phoneAccountId == accountId }

fun callHistoryDayLabel(
    date: LocalDate?,
    today: LocalDate = LocalDate.now(),
    locale: Locale = Locale.getDefault(),
): String = when (date) {
    null -> "Date unavailable"
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> date.format(DateTimeFormatter.ofPattern("EEEE, d MMM", locale))
}
