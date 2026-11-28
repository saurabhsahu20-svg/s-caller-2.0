package com.scaller.premium.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.semantics.Role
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

/** A compact direct-call result; editing and history remain explicit separate actions. */
@Composable
fun ContactSearchRow(contact: ContactEntry, onCall: () -> Unit, onEditNumber: () -> Unit,
    onEditContact: () -> Unit, onHistory: (() -> Unit)? = null) {
    var menu by remember(contact.id, contact.number) { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().testTag("contact-search:${contact.id}:${contact.number}")) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Call ${contact.name}", onClick = onCall)
                .padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                ContactAvatar(contact.name, contact.photoUri, 42.dp, revision = contact.lastUpdatedTimestamp)
                Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(contact.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(contact.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onCall) { SIcon(Symbol.PHONE, color = MaterialTheme.colorScheme.primary,
                description = "Call ${contact.name}, ${contact.number}") }
            Box {
                IconButton(onClick = { menu = true }) { SIcon(Symbol.MORE, description = "More for ${contact.name}") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Edit number before call") }, onClick = { menu = false; onEditNumber() })
                    if (onHistory != null) DropdownMenuItem(text = { Text("Call history") }, onClick = { menu = false; onHistory() })
                    DropdownMenuItem(text = { Text("Edit saved contact") }, onClick = { menu = false; onEditContact() })
                }
            }
        }
    }
}
