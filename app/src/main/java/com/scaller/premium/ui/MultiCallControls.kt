package com.scaller.premium.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.scaller.premium.telecom.CallInfo
import com.scaller.premium.telecom.CallStatus
import com.scaller.premium.telecom.CallUiState

/** Rendering only: the controller revalidates every exact call ID before acting. */
@Composable
fun IncomingCallActions(
    call: CallInfo,
    operationInProgress: Boolean,
    hasOtherActiveCall: Boolean,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (hasOtherActiveCall || !call.canAnswer) {
            Text(
                if (call.canAnswer) "Keep your current call on hold and answer this caller."
                else call.answerUnavailableReason ?: "Answer is temporarily unavailable. Check your other call.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            IncomingAction("Decline", Symbol.END_CALL, DeclineRed, true, onDecline)
            IncomingAction(
                if (call.answerRequiresHold) "Hold & answer" else "Answer",
                Symbol.PHONE, AcceptGreen, call.canAnswer && !operationInProgress, onAnswer,
            )
        }
    }
}

private data class CallControl(
    val label: String,
    val symbol: Symbol,
    val enabled: Boolean,
    val selected: Boolean = false,
    val action: () -> Unit,
)

@Composable
fun MultiCallControls(
    primary: CallInfo,
    state: CallUiState,
    onHold: () -> Unit,
    onSwap: (String, String) -> Unit,
    onMerge: (List<String>) -> Unit,
    onMergeConference: () -> Unit,
    onSwapConference: () -> Unit,
    onAddCall: () -> Unit,
    onManageParticipants: () -> Unit,
) {
    val connected = primary.state == CallStatus.ACTIVE || primary.state == CallStatus.HOLDING
    if (!connected) return
    val idle = !state.operationInProgress && state.calls.none { it.state == CallStatus.RINGING }
    val liveCalls = state.calls.filter { it.state !in setOf(CallStatus.DISCONNECTED, CallStatus.DISCONNECTING) }
    val active = liveCalls.firstOrNull { it.state == CallStatus.ACTIVE }
    val swapTarget = active?.swappableCallIds?.firstOrNull { id ->
        liveCalls.any { it.id == id && it.state == CallStatus.HOLDING }
    }
    val canResume = primary.state != CallStatus.HOLDING ||
        if (active != null) primary.id in active.swappableCallIds
        else liveCalls.none { it.id != primary.id && it.state in setOf(CallStatus.RINGING, CallStatus.DIALING, CallStatus.CONNECTING) }
    val mergeTargets = primary.conferenceableCallIds.filter { id ->
        id != primary.id && liveCalls.any { it.id == id }
    }.distinct()
    val controls = buildList {
        if (primary.canHold) add(CallControl(
            if (primary.state == CallStatus.HOLDING) "Resume" else "Hold", Symbol.HOLD, idle && canResume,
            primary.state == CallStatus.HOLDING, onHold,
        ))
        add(CallControl("Add call", Symbol.PLUS, idle && state.canAddCall, action = onAddCall))
        if (primary.canSwapConference) {
            add(CallControl("Swap calls", Symbol.SWAP, idle, action = onSwapConference))
        } else if (liveCalls.size > 1) {
            add(CallControl("Swap calls", Symbol.SWAP, idle && active != null && swapTarget != null,
                action = { if (active != null && swapTarget != null) onSwap(active.id, swapTarget) }))
        }
        if (primary.canMergeConference) {
            add(CallControl("Merge calls", Symbol.MERGE, idle, action = onMergeConference))
        } else if (liveCalls.size > 1) {
            add(CallControl("Merge calls", Symbol.MERGE, idle && mergeTargets.isNotEmpty(),
                action = { if (mergeTargets.isNotEmpty()) onMerge(mergeTargets) }))
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        controls.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { control ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        FilledIconButton(
                            onClick = control.action, enabled = control.enabled, modifier = Modifier.size(58.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = if (control.selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (control.selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            ),
                        ) { SIcon(control.symbol, Modifier.size(25.dp), description = control.label) }
                        Spacer(Modifier.height(8.dp))
                        Text(control.label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
                            color = if (control.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 3.dp))
                    }
                }
            }
        }
        if (liveCalls.size > 1 && !primary.canMergeConference && mergeTargets.isEmpty()) {
            Text("Your network does not currently offer merging for these calls.",
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
        }
        if (primary.isConference) {
            OutlinedButton(onClick = onManageParticipants, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                SIcon(Symbol.GROUP, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Manage participants")
            }
        }
    }
}

@Composable
private fun IncomingAction(label: String, symbol: Symbol, background: Color, enabled: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(80.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = background, contentColor = Color.White)) {
            SIcon(symbol, Modifier.size(32.dp), if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, label)
        }
        Spacer(Modifier.height(12.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}
