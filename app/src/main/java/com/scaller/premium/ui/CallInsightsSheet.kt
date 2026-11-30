package com.scaller.premium.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.scaller.premium.data.CallInsights
import com.scaller.premium.data.RecentCall
import com.scaller.premium.data.callInsights

/**
 * Read-only insights from the on-device call log. Never requests new permissions,
 * sends data to a server, or modifies call records.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallInsightsSheet(calls: List<RecentCall>, onDismiss: () -> Unit) {
    var days by remember { mutableIntStateOf(7) }
    val now = remember { System.currentTimeMillis() }
    val summary = remember(calls, days, now) { callInsights(calls, days, now) }
    ModalBottomSheet(onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)
            .testTag("call-insights-sheet"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Call insights", style = MaterialTheme.typography.headlineSmall)
            Text("Private summary from your phone's call history. No account or upload.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilterChip(selected = days == 7, onClick = { days = 7 },
                    label = { Text("Last 7 days") }, modifier = Modifier.testTag("insights-7"))
                FilterChip(selected = days == 30, onClick = { days = 30 },
                    label = { Text("Last 30 days") }, modifier = Modifier.testTag("insights-30"))
            }
            InsightRow("Calls recorded", summary.total.toString())
            InsightRow("Incoming", summary.incoming.toString())
            InsightRow("Outgoing", summary.outgoing.toString())
            InsightRow("Missed", summary.missed.toString())
            InsightRow("Declined", summary.rejected.toString())
            InsightRow("Blocked", summary.blocked.toString())
            InsightRow("Talk time", summary.hoursAndMinutes)
            Text("Only calls recorded by Android are counted. Talk time excludes missed/declined calls and is approximate.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Close")
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun InsightRow(label: String, value: String) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}
