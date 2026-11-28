package com.scaller.premium.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scaller.premium.data.CallingSimMode
import com.scaller.premium.data.CallingSimPreference
import com.scaller.premium.telecom.DialerAccount

fun callingSimSummary(
    preference: CallingSimPreference,
    accounts: List<DialerAccount>,
    phoneStatePermission: Boolean = true,
): String = when (preference.mode) {
    CallingSimMode.SYSTEM -> "System default SIM"
    CallingSimMode.ASK -> "Ask every time"
    CallingSimMode.SAVED -> {
        val account = accounts.firstOrNull { it.key.isNotBlank() && it.key == preference.accountKey }
        val label = account?.label ?: preference.accountLabel?.takeIf(String::isNotBlank) ?: "Saved SIM"
        when {
            !phoneStatePermission -> "$label · allow SIM access"
            account == null -> "$label · unavailable"
            account.detail.isNotBlank() -> "$label · ${account.detail}"
            else -> label
        }
    }
}

@Composable
fun CallingSimSettingsCard(
    preference: CallingSimPreference,
    accounts: List<DialerAccount>,
    phoneStatePermission: Boolean,
    onChoose: () -> Unit,
    onPermission: () -> Unit,
) {
    Surface(
        onClick = onChoose,
        modifier = Modifier.fillMaxWidth().testTag("calling-sim-settings"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                        SIcon(Symbol.SIM, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text("Calling SIM", style = MaterialTheme.typography.titleMedium)
                    Text(callingSimSummary(preference, accounts, phoneStatePermission),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
                SIcon(Symbol.CHEVRON, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Choose a SIM for all outgoing calls, or choose each time.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!phoneStatePermission) {
                TextButton(onClick = onPermission, modifier = Modifier.heightIn(min = 48.dp)) { Text("Allow SIM access") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallingSimPreferenceSheet(
    current: CallingSimPreference,
    accounts: List<DialerAccount>,
    phoneStatePermission: Boolean,
    onPermission: () -> Unit,
    onSelect: (CallingSimPreference) -> Unit,
    onDismiss: () -> Unit,
    onSimNetwork: () -> Unit = {},
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Calling SIM", style = MaterialTheme.typography.headlineSmall)
            Text("Your choice is saved for outgoing calls in S Caller.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SimChoiceRow("System default", "Use your phone's default calling SIM.", current.mode == CallingSimMode.SYSTEM,
                    "sim-choice-system", onClick = { onSelect(CallingSimPreference(CallingSimMode.SYSTEM)) })
                SimChoiceRow("Ask every time", "Choose before placing each call.", current.mode == CallingSimMode.ASK,
                    "sim-choice-ask", onClick = { onSelect(CallingSimPreference(CallingSimMode.ASK)) })
                if (phoneStatePermission) {
                    if (accounts.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    accounts.forEach { account ->
                        val saveable = account.key.isNotBlank()
                        SimChoiceRow(account.label,
                            if (saveable) account.detail.ifBlank { "Use this SIM for outgoing calls." } else "Choose this SIM per call with Ask every time.",
                            current.mode == CallingSimMode.SAVED && saveable && current.accountKey == account.key,
                            "sim-choice-account-${account.key}", enabled = saveable,
                            onClick = { onSelect(CallingSimPreference.saved(account.key, account.label)) })
                    }
                }
            }
            when {
                !phoneStatePermission -> {
                    Text("Allow SIM access to show the available SIMs. System default still uses your phone's calling settings.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = onPermission, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Allow SIM access") }
                }
                current.mode == CallingSimMode.SAVED && accounts.none { it.key.isNotBlank() && it.key == current.accountKey } -> {
                    Text("Your saved SIM is unavailable. Choose another SIM or System default before calling.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                accounts.isEmpty() -> {
                    Text("No calling SIM is currently available. Check that a SIM is enabled in your phone's settings.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            OutlinedButton(onClick = onSimNetwork, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                SIcon(Symbol.SIM, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("SIM & network settings")
            }
        }
    }
}

@Composable
private fun SimChoiceRow(
    title: String,
    detail: String,
    selected: Boolean,
    tag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag(tag).selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RadioButton(selected = selected, enabled = enabled, onClick = null)
        }
    }
}
