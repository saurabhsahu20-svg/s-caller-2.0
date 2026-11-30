package com.scaller.premium.data

import android.provider.CallLog

/** Private, on-device insight calculated from the call history already loaded by S Caller. */
data class CallInsights(
    val days: Int,
    val total: Int,
    val incoming: Int,
    val outgoing: Int,
    val missed: Int,
    val rejected: Int,
    val blocked: Int,
    val talkSeconds: Long,
) {
    val hoursAndMinutes: String get() {
        val minutes = talkSeconds / 60
        return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
    }
}

/**
 * Rolling 7- and 30-day summaries; future-dated records, deleted/private metadata,
 * unknown durations and negative values never create inflated statistics.
 * Nothing is transmitted to a server.
 */
fun callInsights(calls: List<RecentCall>, days: Int, nowMillis: Long): CallInsights {
    require(days == 7 || days == 30)
    val millis = days.toLong() * 86_400_000L
    val from = (nowMillis - millis).coerceAtLeast(0)
    var total = 0
    var incoming = 0
    var outgoing = 0
    var missed = 0
    var rejected = 0
    var blocked = 0
    var talk = 0L
    for (call in calls) {
        if (call.timestamp !in from..nowMillis) continue
        total++
        when (call.type) {
            CallLog.Calls.INCOMING_TYPE -> incoming++
            CallLog.Calls.OUTGOING_TYPE -> outgoing++
            CallLog.Calls.MISSED_TYPE -> missed++
            CallLog.Calls.REJECTED_TYPE -> rejected++
            CallLog.Calls.BLOCKED_TYPE -> blocked++
        }
        // Some providers return huge/bad durations. Only accepted completed calls
        // count toward total talk time; cap a single record to one day.
        if (call.type == CallLog.Calls.INCOMING_TYPE || call.type == CallLog.Calls.OUTGOING_TYPE) {
            talk += call.durationSeconds.coerceIn(0L, 86_400L)
        }
    }
    return CallInsights(days, total, incoming, outgoing, missed, rejected, blocked, talk)
}
