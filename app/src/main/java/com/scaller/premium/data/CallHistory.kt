package com.scaller.premium.data

import android.provider.CallLog
import android.telecom.TelecomManager

enum class CallHistoryFilter(val title: String, val callType: Int?) {
    ALL("All", null), INCOMING("Incoming", CallLog.Calls.INCOMING_TYPE),
    OUTGOING("Outgoing", CallLog.Calls.OUTGOING_TYPE), MISSED("Missed", CallLog.Calls.MISSED_TYPE),
}

data class CallHistoryCounts(val total: Int, val incoming: Int, val outgoing: Int, val missed: Int) {
    val other: Int get() = total - incoming - outgoing - missed
    fun forFilter(filter: CallHistoryFilter): Int = when (filter) {
        CallHistoryFilter.ALL -> total
        CallHistoryFilter.INCOMING -> incoming
        CallHistoryFilter.OUTGOING -> outgoing
        CallHistoryFilter.MISSED -> missed
    }
}

fun callHistoryCounts(calls: List<RecentCall>) = CallHistoryCounts(
    calls.size,
    calls.count { it.type == CallLog.Calls.INCOMING_TYPE },
    calls.count { it.type == CallLog.Calls.OUTGOING_TYPE },
    calls.count { it.type == CallLog.Calls.MISSED_TYPE },
)

fun filterCallHistory(calls: List<RecentCall>, filter: CallHistoryFilter): List<RecentCall> =
    if (filter.callType == null) calls else calls.filter { it.type == filter.callType }

/** Formatting is ignored, but country prefixes and every digit remain significant. */
fun historyNumberKey(number: String): String? {
    val candidate = number.trim()
    if (candidate.isBlank() || candidate.length > 128 || candidate.startsWith('-')) return null
    val normalized = StringBuilder()
    for (symbol in candidate) {
        val digit = Character.digit(symbol, 10)
        when {
            digit in 0..9 -> normalized.append(('0'.code + digit).toChar())
            symbol == '+' && normalized.isEmpty() -> normalized.append('+')
            symbol in " -().\u00a0\u202f" -> Unit
            else -> return null
        }
    }
    return normalized.toString().takeIf { it.removePrefix("+").isNotEmpty() }
}

fun RecentCall.visibleNumberKey(): String? =
    if (numberPresentation == TelecomManager.PRESENTATION_ALLOWED) historyNumberKey(number) else null

/** A withheld/invalid number can describe only this record, never a group of unknown callers. */
fun historyForRecord(calls: List<RecentCall>, selected: RecentCall): List<RecentCall> {
    val key = selected.visibleNumberKey()
    return calls.filter { if (key == null) it.id == selected.id else it.visibleNumberKey() == key }
}

/** The provider has no exact end field. Do not invent an end for zero/invalid durations. */
fun approximateCallEnd(call: RecentCall): Long? {
    if (call.timestamp <= 0 || call.durationSeconds <= 0) return null
    return try { Math.addExact(call.timestamp, Math.multiplyExact(call.durationSeconds, 1_000L)) }
    catch (_: ArithmeticException) { null }
}

fun formatRecordedDuration(seconds: Long): String {
    if (seconds < 0) return "Not recorded"
    val hours = seconds / 3_600
    val minutes = (seconds % 3_600) / 60
    val remainder = seconds % 60
    return if (hours > 0) "${hours}h ${minutes}m ${remainder}s" else if (minutes > 0) "${minutes}m ${remainder}s" else "${remainder}s"
}

/** Only visible valid numbers leave selection; no caller names or history metadata are included. */
fun selectedHistoryNumbers(calls: List<RecentCall>, selectedIds: Set<Long>): List<String> =
    calls.asSequence().filter { it.id in selectedIds }.mapNotNull { it.visibleNumberKey() }.distinct().toList()
