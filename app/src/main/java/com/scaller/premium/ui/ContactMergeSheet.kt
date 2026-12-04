package com.scaller.premium.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.scaller.premium.data.ContactEntry

/**
 * Shows a human-reviewed pair before the provider joins their raw contacts.
 * Never automatically merges matching names, and never deletes a phone number.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactMergeSheet(
    source: ContactEntry,
    contacts: List<ContactEntry>,
    busy: Boolean,
    error: String?,
    onConfirm: (ContactEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val candidates = remember(source, contacts) {
        contacts.filter { it.id != source.id }.distinctBy { it.id }
            .sortedWith(compareBy<ContactEntry> {
                if (it.name.trim().equals(source.name.trim(), ignoreCase = true)) 0
                else if (it.canonicalNumber != null && it.canonicalNumber == source.canonicalNumber) 1
                else 2
            }.thenBy { it.name.lowercase() })
    }
    var query by remember(source.id) { mutableStateOf("") }
    var selectedId by remember(source.id) { mutableStateOf<Long?>(null) }
    var confirmed by remember(source.id) { mutableStateOf(false) }
    val selected = candidates.firstOrNull { it.id == selectedId }
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Merge saved contacts", style = MaterialTheme.typography.headlineSmall)
            Text("Keep: ${source.name} · ${source.number}")
            Text("Choose the other contact. Both contacts' numbers remain. Only same-account, single-source pairs can be joined.")
            OutlinedTextField(query, { query = it; confirmed = false },
                modifier = Modifier.fillMaxWidth().testTag("merge-search"),
                label = { Text("Find contact by name or number") }, singleLine = true)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                items(candidates.filter {
                    query.isBlank() || it.name.contains(query, true) || it.number.contains(query)
                }, key = { it.id }) { contact ->
                    ListItem(
                        headlineContent = { Text(contact.name) },
                        supportingContent = { Text(contact.number) },
                        trailingContent = { RadioButton(selected = selectedId == contact.id, onClick = null) },
                        modifier = Modifier.fillMaxWidth().clickable(enabled = !busy) {
                            selectedId = contact.id
                            confirmed = false
                        }.testTag("merge-target:${contact.id}"),
                    )
                }
            }
            if (selected != null) {
                Text("Selected: ${selected.name} · ${selected.number}")
                if (!confirmed) {
                    FilledTonalButton(onClick = { confirmed = true }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().testTag("merge-review")) {
                        Text("Review merge")
                    }
                } else {
                    Text("Confirm joining these two contacts. Changes may sync to your account. No contacts or numbers will be deleted by S Caller.")
                    Button(onClick = { onConfirm(selected) }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().testTag("merge-confirm")) {
                        Text(if (busy) "Merging…" else "Confirm merge")
                    }
                }
            }
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel")
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
