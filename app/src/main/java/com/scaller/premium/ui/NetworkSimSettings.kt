package com.scaller.premium.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.scaller.premium.data.NetworkSimDefaults
import com.scaller.premium.data.NetworkSimReadState

@Composable
fun NetworkSimSettingsCard(
    defaults: NetworkSimDefaults,
    onSmsSim: () -> Unit,
    onDataSim: () -> Unit,
    onPermission: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().testTag("settings-sms-data")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("SMS & mobile data", style = MaterialTheme.typography.titleMedium)
            SystemSimRow(Symbol.MESSAGE, "SMS SIM", defaults.smsSummary, "Choose SMS SIM",
                "settings-sms-sim", onSmsSim)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SystemSimRow(Symbol.SIM, "Mobile data SIM", defaults.dataSummary, "Choose mobile data SIM",
                "settings-data-sim", onDataSim)
            if (defaults.state == NetworkSimReadState.PERMISSION_REQUIRED) {
                OutlinedButton(onClick = onPermission,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings-network-sim-permission")) {
                    Text("Show SMS and data SIM names")
                }
            }
            Text("Choose these SIMs in your phone's network settings. Your Messages app may also let you choose a SIM before sending.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SystemSimRow(symbol: Symbol, title: String, summary: String, action: String, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).testTag(tag)
        .clickable(role = Role.Button, onClickLabel = action, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        SIcon(symbol, color = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Choose in phone settings", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        SIcon(Symbol.CHEVRON, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
