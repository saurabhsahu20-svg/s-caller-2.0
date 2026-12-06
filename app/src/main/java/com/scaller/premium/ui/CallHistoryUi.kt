package com.scaller.premium.ui

import android.provider.CallLog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scaller.premium.data.*
import com.scaller.premium.telecom.DialerActions
import java.time.Instant
import java.time.LocalDate
import java.time.format.FormatStyle
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun CallHistoryFilters(counts: CallHistoryCounts, selected: CallHistoryFilter, onSelect: (CallHistoryFilter) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CallHistoryFilter.entries.forEach { filter ->
            FilterChip(
                selected = selected == filter,
                onClick = { onSelect(filter) },
                label = { Text("${filter.title} (${counts.forFilter(filter)})") },
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
            )
        }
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
    val hasNumber = call.visibleNumberKey() != null
    val title = call.name.ifBlank { if (hasNumber) call.number else "Private caller" }
    val count = groupCounts?.total
    val typeColor = historyTypeColor(call.type)
    Surface(shape = RoundedCornerShape(18.dp), color = historyCardColor(call.type)) {
        if (selectionMode) {
            Row(Modifier.fillMaxWidth().toggleable(selected, role = Role.Checkbox, onValueChange = { onSelect() }).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = selected, onCheckedChange = null)
                Column(Modifier.weight(1f).padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold, fontSize = 17.sp), color = typeColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (hasNumber && call.number != title) Text(call.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (count == null) callTypeLabel(call.type) else shortCallCount(count),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            SwipeActionRow(
                label = title, onCall = onCall, onMessage = onMessage,
                enabled = hasNumber, swipeEnabled = swipeEnabled,
                onTap = onDetails, onTapLabel = "View call history for $title",
                modifier = Modifier.testTag("history-row:$rowKey"),
            ) {
                Row(Modifier.fillMaxWidth().background(historyCardColor(call.type)).padding(start = 12.dp, end = 2.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ContactAvatar(title, size = 44.dp)
                    Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold, fontSize = 17.sp),
                            color = typeColor,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (hasNumber && call.number != title) Text(call.number, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            SIcon(historyTypeSymbol(call.type), Modifier.size(19.dp), typeColor, description = "${callTypeLabel(call.type)} call")
                            Text(compactStartLabel(call.timestamp), modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = typeColor,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (count != null) Text(shortCallCount(count), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = typeColor, maxLines = 1)
                        }
                    }
                    IconButton(onClick = onCall, enabled = hasNumber, modifier = Modifier.size(48.dp)) {
                        SIcon(Symbol.PHONE, Modifier.size(21.dp),
                            color = if (hasNumber) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f),
                            description = "Call $title")
                    }
                    if (onEditNumber != null || onDelete != null) {
                        Box {
                            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(48.dp).testTag("history-more:$rowKey")) {
                                SIcon(Symbol.MORE, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant, description = "More for $title")
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(text = { Text(detailsLabel) }, onClick = { menuExpanded = false; onDetails() })
                                DropdownMenuItem(text = { Text("Message") }, enabled = hasNumber, onClick = { menuExpanded = false; onMessage() })
                                DropdownMenuItem(text = { Text("WhatsApp") }, enabled = hasNumber, onClick = { menuExpanded = false; onWhatsApp() })
                                DropdownMenuItem(text = { Text("Telegram") }, enabled = hasNumber, onClick = { menuExpanded = false; onTelegram() })
                                if (onEditNumber != null) DropdownMenuItem(
                                    text = { Text("Edit number before call") }, enabled = hasNumber,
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
    onDeleteSelected: ((List<Long>) -> Unit)? = null,
    onWhatsApp: (() -> Unit)? = null,
    onTelegram: (() -> Unit)? = null,
    onReportSpam: (() -> Unit)? = null,
    onTrustCaller: (() -> Unit)? = null,
    onClearSpamFlag: (() -> Unit)? = null,
    callerFlagLabel: String? = null,
) {
    val counts = callHistoryCounts(history)
    val orderedHistory = remember(history) { history.sortedWith(compareByDescending<RecentCall> { it.timestamp }.thenByDescending { it.id }) }
    val context = LocalContext.current
    val phoneAccountLabels = remember(history, context) {
        val reported = DialerActions.availableAccounts(context).associateBy { it.handle.id }
        orderedHistory.mapNotNull { it.phoneAccountId }.distinct().mapIndexed { index, id ->
            val account = reported[id]
            // Only claim a SIM slot when Android supplied a verified slot.
            val slot = account?.detail?.split(" · ")?.firstOrNull { it.matches(Regex("SIM [0-9]+")) }
            id to (slot ?: account?.label?.takeIf(String::isNotBlank) ?: "Phone line ${index + 1}")
        }
    }
    var selectedAccountId by remember(call.id) { mutableStateOf<String?>(null) }
    val visibleHistory = remember(orderedHistory, selectedAccountId) {
        filterHistoryByPhoneAccount(orderedHistory, selectedAccountId)
    }
    val days = remember(visibleHistory) { historyByCalendarDay(visibleHistory) }
    var expandedRecordId by remember(call.id) { mutableStateOf<Long?>(null) }
    val hasNumber = call.visibleNumberKey() != null
    val title = contact?.name ?: call.name.ifBlank { if (hasNumber) call.number else "Private caller" }
    var menuExpanded by remember(call.id) { mutableStateOf(false) }
    var showRecordedDetails by remember(call.id) { mutableStateOf(false) }
    var selectingHistory by remember(call.id) { mutableStateOf(false) }
    var selectedHistoryIds by remember(call.id, history) { mutableStateOf<Set<Long>>(emptySet()) }
    val maximumHeight = (LocalConfiguration.current.screenHeightDp * .96f).dp
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = maximumHeight).testTag("history-details-list"),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "detail-heading") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ContactAvatar(title, contact?.photoUri, 48.dp, revision = contact?.lastUpdatedTimestamp ?: 0)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("Call history", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold), color = historyTypeColor(call.type))
                        if (hasNumber) Text(call.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }, modifier = Modifier.testTag("history-details-more")) {
                            SIcon(Symbol.MORE, description = "More call history actions")
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(text = { Text("Selected call details") }, onClick = { menuExpanded = false; showRecordedDetails = !showRecordedDetails })
                            if (hasNumber && onReportSpam != null) DropdownMenuItem(
                                text = { Text("Mark/report spam or scam") },
                                onClick = { menuExpanded = false; onReportSpam() })
                            if (hasNumber && onTrustCaller != null) DropdownMenuItem(
                                text = { Text("Mark this caller as trusted") },
                                onClick = { menuExpanded = false; onTrustCaller() })
                            if (hasNumber && onClearSpamFlag != null && callerFlagLabel != null) DropdownMenuItem(
                                text = { Text("Clear my caller report") },
                                onClick = { menuExpanded = false; onClearSpamFlag() })
                            if (onEditNumber != null) DropdownMenuItem(text = { Text("Edit number before call") }, enabled = hasNumber,
                                onClick = { menuExpanded = false; onEditNumber() })
                            if (onEditContact != null) DropdownMenuItem(text = { Text("Edit saved contact") },
                                onClick = { menuExpanded = false; onEditContact() })
                            if (onDelete != null) DropdownMenuItem(text = { Text("Delete this call", color = MaterialTheme.colorScheme.error) },
                                onClick = { menuExpanded = false; onDelete() })
                            if (onDeleteGroup != null) DropdownMenuItem(
                                text = { Text("Delete group (${shortCallCount(history.size)})", color = MaterialTheme.colorScheme.error) },
                                modifier = Modifier.testTag("history-group-delete"),
                                onClick = { menuExpanded = false; onDeleteGroup() },
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) { SIcon(Symbol.CLOSE, description = "Close call details") }
                }
            }
            if (callerFlagLabel != null) item(key = "caller-report-status") {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp)) {
                    Text("Your local caller label: $callerFlagLabel",
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            item(key = "detail-actions") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onCall, enabled = hasNumber, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
                        SIcon(Symbol.PHONE, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Call")
                    }
                    FilledTonalButton(onClick = onMessage, enabled = hasNumber, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
                        SIcon(Symbol.MESSAGE, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Message")
                    }
                }
                if (onWhatsApp != null || onTelegram != null) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (onWhatsApp != null) OutlinedButton(onClick = onWhatsApp, enabled = hasNumber,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
                        SIcon(Symbol.WHATSAPP, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("WhatsApp")
                    }
                    if (onTelegram != null) OutlinedButton(onClick = onTelegram, enabled = hasNumber,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
                        SIcon(Symbol.TELEGRAM, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Telegram")
                    }
                }
            }
            item(key = "detail-sim-filters") {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedAccountId == null,
                            onClick = { selectedAccountId = null; expandedRecordId = null },
                            label = { Text("All") },
                            modifier = Modifier.testTag("history-sim-all").heightIn(min = 48.dp)
                        )
                        phoneAccountLabels.forEach { (id, label) ->
                            FilterChip(
                                selected = selectedAccountId == id,
                                onClick = { selectedAccountId = id; expandedRecordId = null },
                                label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    if (phoneAccountLabels.isEmpty()) Text(
                        "SIM filters appear when Android provides call-log SIM information.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (showRecordedDetails) item(key = "recorded-times") {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        DetailValue("Type", callTypeLabel(call.type))
                        DetailValue("Recorded start", recordedStartLabel(call.timestamp))
                        DetailValue("Recorded duration", formatRecordedDuration(call.durationSeconds))
                        DetailValue("Approximate end", approximateCallEnd(call)?.let(::recordedStartLabel) ?: "Unavailable from this record")
                        Text("End time is estimated from Android's recorded start and duration; ringing or waiting can make it differ.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item(key = "history-counts") {
                Text(if (hasNumber) "All calls · ${visibleHistory.size}" else "This call", style = MaterialTheme.typography.titleMedium)
                Text(groupCountLabel(callHistoryCounts(visibleHistory)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp))
                if (onDeleteSelected != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            selectingHistory = !selectingHistory
                            selectedHistoryIds = emptySet()
                        }, modifier = Modifier.testTag("history-select-mode")) {
                            Text(if (selectingHistory) "Cancel selection" else "Select calls")
                        }
                        if (selectingHistory) {
                            Spacer(Modifier.weight(1f))
                            Text("${selectedHistoryIds.size} selected", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (selectingHistory) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = {
                                selectedHistoryIds = if (selectedHistoryIds.size == visibleHistory.size) emptySet()
                                    else visibleHistory.map { it.id }.toSet()
                            }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("history-select-all")) {
                                Text(if (selectedHistoryIds.size == orderedHistory.size) "Clear all" else "Select all")
                            }
                            Button(onClick = {
                                // The existing guarded delete confirmation is still required.
                                onDeleteSelected(selectedHistoryIds.sorted())
                            }, enabled = selectedHistoryIds.isNotEmpty(),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("history-delete-selected")) {
                                Text("Delete (${selectedHistoryIds.size})")
                            }
                        }
                        Text("You will review and confirm before selected calls are deleted. Saved contacts are unaffected.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            days.forEach { day ->
                item(key = "day-header:${day.date}") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        shape = RoundedCornerShape(topStart = 17.dp, topEnd = 17.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .58f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
                    ) {
                        Text(
                            callHistoryDayLabel(day.date),
                            modifier = Modifier.padding(horizontal = 17.dp, vertical = 17.dp),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(day.records, key = { "detail:${it.id}" }) { record ->
                    val color = historyTypeColor(record.type)
                    val isMissed = record.type == CallLog.Calls.MISSED_TYPE
                    val label = record.phoneAccountId?.let { id ->
                        phoneAccountLabels.firstOrNull { it.first == id }?.second
                    } ?: "SIM unknown"
                    val time = remember(record.timestamp) {
                        if (record.timestamp <= 0L) "--:--"
                        else DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
                            .withZone(ZoneId.systemDefault())
                            .format(Instant.ofEpochMilli(record.timestamp))
                    }
                    val expanded = expandedRecordId == record.id
                    Surface(
                        shape = RoundedCornerShape(bottomStart = if (record == day.records.last()) 17.dp else 0.dp,
                            bottomEnd = if (record == day.records.last()) 17.dp else 0.dp),
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .40f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f))
                    ) {
                        Column {
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(enabled = !selectingHistory) {
                                        expandedRecordId = if (expanded) null else record.id
                                    }
                                    .testTag("history-call:${record.id}")
                                    .padding(start = 14.dp, end = 6.dp, top = 14.dp, bottom = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SIcon(historyTypeSymbol(record.type), Modifier.size(22.dp),
                                    if (isMissed) color else MaterialTheme.colorScheme.onSurfaceVariant)
                                Column(Modifier.weight(1f).padding(start = 18.dp, end = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(time, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                                    Text(
                                        "$label · ${callTypeLabel(record.type)} · " +
                                            (record.number.takeIf { record.visibleNumberKey() != null } ?: "Private"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (record.durationSeconds > 0 && !isMissed) Text(
                                    formatRecordedDuration(record.durationSeconds),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (selectingHistory && onDeleteSelected != null) {
                                    Checkbox(
                                        checked = record.id in selectedHistoryIds,
                                        onCheckedChange = { checked ->
                                            selectedHistoryIds = if (checked) selectedHistoryIds + record.id
                                                else selectedHistoryIds - record.id
                                        },
                                        modifier = Modifier.size(48.dp).testTag("history-select:${record.id}")
                                    )
                                } else if (onDeleteRecord != null) IconButton(
                                    onClick = { onDeleteRecord(record) },
                                    modifier = Modifier.size(48.dp).testTag("history-record-delete:${record.id}")
                                ) {
                                    SIcon(Symbol.DELETE, Modifier.size(18.dp), MaterialTheme.colorScheme.error,
                                        description = "Delete this ${callTypeLabel(record.type).lowercase()} call from ${recordedStartLabel(record.timestamp)}")
                                }
                            }
                            if (expanded) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .3f))
                                Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    DetailValue("Call direction", callTypeLabel(record.type))
                                    DetailValue("Recorded at", recordedStartLabel(record.timestamp))
                                    DetailValue("Call duration", formatRecordedDuration(record.durationSeconds))
                                    DetailValue("Approximate end time",
                                        approximateCallEnd(record)?.let(::recordedStartLabel) ?: "Not recorded")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun shortCallCount(count: Int): String = "$count ${if (count == 1) "call" else "calls"}"

private fun compactStartLabel(timestamp: Long): String {
    if (timestamp <= 0) return "No date"
    val zone = ZoneId.systemDefault()
    val instant = Instant.ofEpochMilli(timestamp)
    val date = instant.atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    if (date == today.minusDays(1)) return "Yesterday"
    val formatter = if (date == today) DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault())
        else DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yyyy", Locale.getDefault())
    return formatter.withZone(zone).format(instant)
}

private fun historyTypeSymbol(type: Int): Symbol = when (type) {
    CallLog.Calls.OUTGOING_TYPE -> Symbol.OUTGOING
    CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE, CallLog.Calls.BLOCKED_TYPE -> Symbol.MISSED
    else -> Symbol.INCOMING
}

/** Deep crimson, forest green and cobalt on light surfaces, brighter accessible equivalents on dark. */
@Composable
internal fun historyTypeColor(type: Int): Color {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .36f
    return when (type) {
        CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE, CallLog.Calls.BLOCKED_TYPE ->
            if (dark) Color(0xFFFF6878) else Color(0xFFAE102B)
        CallLog.Calls.OUTGOING_TYPE -> if (dark) Color(0xFF80AEFF) else Color(0xFF114B9F)
        CallLog.Calls.INCOMING_TYPE -> if (dark) Color(0xFF41DB96) else Color(0xFF04623F)
        else -> MaterialTheme.colorScheme.onSurface
    }
}

@Composable
private fun historyCardColor(type: Int): Color =
    historyTypeColor(type).copy(alpha = .085f).compositeOver(MaterialTheme.colorScheme.surface)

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
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(Locale.getDefault())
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
