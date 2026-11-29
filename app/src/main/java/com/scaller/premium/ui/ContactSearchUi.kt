package com.scaller.premium.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scaller.premium.data.ContactEntry

/** Search stays above the results and keyboard; typing never invokes a call. */
@Composable
fun ContactSearchHeader(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit) {
    val requester = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { requester.requestFocus(); keyboard?.show() }
    Row(Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { SIcon(Symbol.ARROW_BACK, description = "Close search") }
        OutlinedTextField(value = query, onValueChange = onQueryChange, singleLine = true,
            placeholder = { Text("Name or phone number", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { SIcon(Symbol.SEARCH) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQueryChange("") }) { SIcon(Symbol.CLOSE, description = "Clear search") } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); keyboard?.hide() }),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.weight(1f).focusRequester(requester).testTag("contact-search-query"))
    }
}

/** Compact search results retain the same call/message gestures as the Contacts list. */
@Composable
fun ContactSearchRow(contact: ContactEntry, onCall: () -> Unit, onMessage: () -> Unit,
    onDetails: () -> Unit, swipeEnabled: Boolean, onEditNumber: () -> Unit, onEditContact: () -> Unit,
    onHistory: (() -> Unit)? = null) {
    // A replacement result must never inherit a drag or menu from another number.
    key(contact.id, contact.number) {
        var menu by remember { mutableStateOf(false) }
        val title = contact.name.ifBlank { contact.number }
        SwipeActionRow(
            label = title, onCall = onCall, onMessage = onMessage,
            enabled = contact.number.isNotBlank(), swipeEnabled = swipeEnabled,
            onTap = onDetails, onTapLabel = "Open contact details for $title",
            modifier = Modifier.testTag("contact-search:${contact.id}:${contact.number}"),
        ) {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        ContactAvatar(title, contact.photoUri, 42.dp, revision = contact.lastUpdatedTimestamp)
                        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(contact.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(onClick = onCall, enabled = contact.number.isNotBlank()) { SIcon(Symbol.PHONE, color = MaterialTheme.colorScheme.primary,
                        description = "Call $title, ${contact.number}") }
                    Box {
                        IconButton(onClick = { menu = true }) { SIcon(Symbol.MORE, description = "More for $title") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Edit number before call") }, onClick = { menu = false; onEditNumber() })
                            if (onHistory != null) DropdownMenuItem(text = { Text("Call history") }, onClick = { menu = false; onHistory() })
                            DropdownMenuItem(text = { Text("Edit saved contact") }, onClick = { menu = false; onEditContact() })
                        }
                    }
                }
            }
        }
    }
}
