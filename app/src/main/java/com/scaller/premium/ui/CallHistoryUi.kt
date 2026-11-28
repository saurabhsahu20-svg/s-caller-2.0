package com.scaller.premium.ui

import android.provider.CallLog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scaller.premium.data.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun CallHistoryFilters(counts: CallHistoryCounts, selected: CallHistoryFilter, onSelect: (CallHistoryFilter) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        CallHistoryFilter.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { filter ->
                    FilterChip(selected = selected == filter, onClick = { onSelect(filter) },
                        label = { Text("${filter.title} (${counts.forFilter(filter)})") },
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp))
                }
            }
        }
        if (counts.other > 0) Text("${counts.other} declined, blocked or other calls are included in All.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun CallHistorySelectionBar(
    selectedCount: Int,
    numberCount: Int,
    allShownSelected: Boolean,
    onSelectShown: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onCancel: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("$selectedCount selected", style = MaterialTheme.typography.titleMedium)
                    Text("$numberCount available numbers", style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(onClick = onCancel) { SIcon(Symbol.CLOSE, description = "Cancel selection") }
            }
            TextButton(onClick = onSelectShown) { Text(if (allShownSelected) "Clear selection" else "Select shown") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onCopy, enabled = numberCount > 0, modifier = Modifier.weight(1f)) { SIcon(Symbol.COPY, Modifier.size(18.dp)); Spacer(Modifier.width(5.dp)); Text("Copy") }
                TextButton(onClick = onShare, enabled = numberCount > 0, modifier = Modifier.weight(1f)) { SIcon(Symbol.SHARE, Modifier.size(18.dp)); Spacer(Modifier.width(5.dp)); Text("Share") }
            }
            if (onDelete != null) {
                OutlinedButton(onClick = onDelete, enabled = selectedCount > 0,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Delete selected calls")
                }
            }
            Text(if (onDelete == null) "Only visible phone numbers are copied or shared." else
                "Delete removes selected entries from your phone's call history after confirmation.", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun CallHistoryCard(
    call: RecentCall,
    swipeEnabled: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onSelect: () -> Unit,
    onDetails: () -> Unit,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onWhatsApp: () -> Unit,
    onTelegram: () -> Unit,
    onEditNumber: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    CallHistoryRow(call, "record:${call.id}", null, "Details", "Delete this call",
        swipeEnabled, selectionMode, selected, onSelect, onDetails, onCall, onMessage,
        onWhatsApp, onTelegram, onEditNumber, onDelete)
}

@Composable
fun CallHistoryGroupCard(
    group: CallHistoryGroup,
    swipeEnabled: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onSelect: () -> Unit,
    onDetails: () -> Unit,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onWhatsApp: () -> Unit,
    onTelegram: () -> Unit,
    onEditNumber: (() -> Unit)? = null,
    onDeleteGroup: (() -> Unit)? = null,
) {
    CallHistoryRow(group.latest, group.key, group.counts, "History", "Delete group",
        swipeEnabled, selectionMode, selected, onSelect, onDetails, onCall, onMessage,
        onWhatsApp, onTelegram, onEditNumber, onDeleteGroup)
}

@Composable
private fun CallHistoryRow(
    call: RecentCall,
    rowKey: String,
    groupCounts: CallHistoryCounts?,
    detailsLabel: String,
    deleteLabel: String,
    swipeEnabled: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onSelect: () -> Unit,
    onDetails: () -> Unit,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onWhatsApp: () -> Unit,
    onTelegram: () -> Unit,
    onEditNumber: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    var menuExpanded by remember(rowKey, call.id, selectionMode) { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
        if (selectionMode) {
            Row(Modifier.fillMaxWidth().toggleable(selected, role = Role.Checkbox, onValueChange = { onSelect() }).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = selected, onCheckedChange = null)
                Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(call.name.ifBlank { call.number.ifBlank { "Private caller" } }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (call.number.isNotBlank()) Text(call.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${callTypeLabel(call.type)} · ${recordedStartLabel(call.timestamp)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (groupCounts != null) Text(groupCountLabel(groupCounts), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            Column {
                RecentCard(call, swipeEnabled, onCall, onMessage, onWhatsApp, onTelegram)
                HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
                if (groupCounts != null) Text(groupCountLabel(groupCounts),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp))
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text((if (groupCounts == null) "" else "Latest · ") + formatRecordedDuration(call.durationSeconds),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDetails) { SIcon(Symbol.INFO, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(detailsLabel) }
                    if (onEditNumber != null || onDelete != null) {
                        Box {
                            TextButton(onClick = { menuExpanded = true }) { Text("More") }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                if (onEditNumber != null) DropdownMenuItem(
                                    text = { Text("Edit number before call") },
                                    enabled = call.visibleNumberKey() != null,
                                    onClick = { menuExpanded = false; onEditNumber() },
                                )
                                if (onDelete != null) DropdownMenuItem(
                                    text = { Text(deleteLabel, color = MaterialTheme.colorScheme.error) },
                                    onClick = { menuExpanded = false; onDelete() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallHistoryDetailsSheet(
    call: RecentCall,
    history: List<RecentCall>,
    contact: ContactEntry?,
    onDismiss: () -> Unit,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onEditNumber: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onEditContact: (() -> Unit)? = null,
    onDeleteRecord: ((RecentCall) -> Unit)? = null,
    onDeleteGroup: (() -> Unit)? = null,
) {
    val counts = callHistoryCounts(history)
    val hasNumber = call.visibleNumberKey() != null
    val title = contact?.name ?: call.name.ifBlank { call.number.ifBlank { "Private caller" } }
    val maximumHeight = (LocalConfiguration.current.screenHeightDp * .76f).dp
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = maximumHeight).testTag("history-details-list"), contentPadding = PaddingValues(start = 22.dp, end = 22.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "detail-heading") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ContactAvatar(title, contact?.photoUri, 52.dp, revision = contact?.lastUpdatedTimestamp ?: 0)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("Call details", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        if (call.number.isNotBlank()) Text(call.number, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss) { SIcon(Symbol.CLOSE, description = "Close call details") }
                }
            }
            item(key = "detail-actions") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onCall, enabled = hasNumber, modifier = Modifier.weight(1f)) { SIcon(Symbol.PHONE, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Call") }
                    FilledTonalButton(onClick = onMessage, enabled = hasNumber, modifier = Modifier.weight(1f)) { SIcon(Symbol.MESSAGE, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Message") }
                }
            }
            if (onEditNumber != null || onEditContact != null || onDelete != null || onDeleteGroup != null) {
                item(key = "detail-manage-actions") {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (onEditNumber != null) TextButton(onClick = onEditNumber, enabled = hasNumber,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Edit number before call") }
                        if (onEditContact != null) TextButton(onClick = onEditContact,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Edit saved contact") }
                        if (onDelete != null) OutlinedButton(onClick = onDelete,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Delete this call") }
                        if (onDeleteGroup != null) OutlinedButton(onClick = onDeleteGroup,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("history-group-delete")) {
                            Text("Delete group (${history.size} ${if (history.size == 1) "call" else "calls"})")
                        }
                    }
                }
            }
            item(key = "recorded-times") {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailValue("Type", callTypeLabel(call.type))
                        DetailValue("Recorded start", recordedStartLabel(call.timestamp))
                        DetailValue("Recorded duration", formatRecordedDuration(call.durationSeconds))
                        DetailValue("Approximate end", approximateCallEnd(call)?.let(::recordedStartLabel) ?: "Unavailable from this record")
                        Text("Android's call log does not provide an exact end time. This estimate adds recorded duration to recorded start; ringing or waiting time may make it differ.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item(key = "history-counts") {
                Text(if (hasNumber) "Available history for this number" else "This entry only", style = MaterialTheme.typography.titleMedium)
                Text("${counts.total} total · ${counts.incoming} incoming · ${counts.outgoing} outgoing · ${counts.missed} missed", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (hasNumber) "All matching records currently available from Android, including recognized country-code formats." else "The caller number is unavailable. Other private calls are not grouped with this one.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
            items(history, key = { "detail:${it.id}" }) { record ->
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(callTypeLabel(record.type), style = MaterialTheme.typography.labelLarge, color = if (record.type == CallLog.Calls.MISSED_TYPE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        Text(recordedStartLabel(record.timestamp), style = MaterialTheme.typography.bodyMedium)
                        Text(formatRecordedDuration(record.durationSeconds), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (onDeleteRecord != null) TextButton(onClick = { onDeleteRecord(record) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp).testTag("history-record-delete:${record.id}")) {
                            Text("Delete this call")
                        }
                    }
                }
            }
        }
    }
}

private fun groupCountLabel(counts: CallHistoryCounts): String =
    "${counts.total} ${if (counts.total == 1) "call" else "calls"} · ${counts.incoming} incoming · ${counts.outgoing} outgoing · ${counts.missed} missed" +
        if (counts.other > 0) " · ${counts.other} other" else ""

@Composable
private fun DetailValue(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun recordedStartLabel(timestamp: Long): String = if (timestamp <= 0) "Not recorded" else
    DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm:ss.SSS z", Locale.getDefault())
        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(timestamp))

private fun callTypeLabel(type: Int): String = when (type) {
    CallLog.Calls.INCOMING_TYPE -> "Incoming"
    CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
    CallLog.Calls.MISSED_TYPE -> "Missed"
    CallLog.Calls.REJECTED_TYPE -> "Declined"
    CallLog.Calls.BLOCKED_TYPE -> "Blocked"
    CallLog.Calls.VOICEMAIL_TYPE -> "Voicemail"
    CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> "Answered elsewhere"
    else -> "Call"
}
