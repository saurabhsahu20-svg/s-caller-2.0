package com.scaller.premium.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.data.SPEED_DIAL_SLOTS
import com.scaller.premium.data.SpeedDialEntry
import com.scaller.premium.data.searchContactEntries
import com.scaller.premium.data.validatedSpeedDialEntry

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedDialSettingsSheet(
    assignments: Map<Int, SpeedDialEntry>,
    contacts: List<ContactEntry>,
    contactsAllowed: Boolean,
    onAllowContacts: () -> Unit,
    onSave: suspend (Int, SpeedDialEntry?) -> Unit,
    onDismiss: () -> Unit,
    initialSlot: Int? = null,
) {
    val focus = LocalFocusManager.current
    var selectedSlot by rememberSaveable(initialSlot) { mutableStateOf(initialSlot?.takeIf { it in SPEED_DIAL_SLOTS }) }
    val phoneFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    fun field(text: String) = TextFieldValue(text, selection = TextRange(text.length))
    var draftName by rememberSaveable(initialSlot, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(field(initialSlot?.let { assignments[it]?.name }.orEmpty()))
    }
    var draftNumber by rememberSaveable(initialSlot, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(field(initialSlot?.let { assignments[it]?.number }.orEmpty()))
    }
    var choosingContact by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(contactsAllowed) { if (!contactsAllowed) choosingContact = false }

    fun editSlot(slot: Int) {
        focus.clearFocus()
        saveError = null
        draftName = field(assignments[slot]?.name.orEmpty())
        draftNumber = field(assignments[slot]?.number.orEmpty())
        query = ""
        choosingContact = false
        selectedSlot = slot
    }

    fun persist(slot: Int, entry: SpeedDialEntry?) {
        if (saving) return
        saving = true
        saveError = null
        focus.clearFocus()
        scope.launch {
            try {
                onSave(slot, entry)
                selectedSlot = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                saveError = "Could not save this speed dial. Please try again."
            } finally {
                saving = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val slot = selectedSlot
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (slot != null) IconButton(
                    enabled = !saving,
                    onClick = { focus.clearFocus(); if (choosingContact) choosingContact = false else selectedSlot = null },
                    modifier = Modifier.semantics { contentDescription = if (choosingContact) "Back to speed dial editor" else "Back to speed dial keys" },
                ) { SIcon(Symbol.ARROW_BACK) }
                Text(
                    when { slot == null -> "Speed dial"; choosingContact -> "Choose a number"; else -> "Speed dial $slot" },
                    style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f),
                )
                IconButton(enabled = !saving, onClick = { focus.clearFocus(); onDismiss() }) { SIcon(Symbol.CLOSE, description = "Close speed dial") }
            }
            if (slot == null) {
                Text("Hold a key from 2 to 9 on an empty keypad to call your saved number.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SPEED_DIAL_SLOTS.forEach { key ->
                        val entry = assignments[key]
                        Surface(
                            onClick = { editSlot(key) },
                            modifier = Modifier.fillMaxWidth().testTag("speed-dial-slot-$key")
                                .semantics { contentDescription = "Speed dial key $key" },
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                        Text(key.toString(), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                }
                                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                    Text(entry?.name ?: "Add a person", style = MaterialTheme.typography.titleMedium,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(entry?.number ?: "Not assigned", style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                SIcon(if (entry == null) Symbol.PLUS else Symbol.CHEVRON, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            } else if (choosingContact && contactsAllowed) {
                Text("Choose the exact number, then tap Save. This does not place a call.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().testTag("speed-dial-contact-query"),
                    label = { Text("Search contacts") }, leadingIcon = { SIcon(Symbol.SEARCH) }, singleLine = true,
                )
                val shown = remember(contacts, query) { searchContactEntries(contacts, query).distinctBy { it.id to it.number } }
                if (shown.isEmpty()) Text(if (contacts.isEmpty()) "No saved contacts. Go back to enter a number." else "No matching contacts.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).testTag("speed-dial-contact-list")) {
                    items(shown, key = { "${it.id}:${it.number}" }) { contact ->
                        val entry = runCatching { validatedSpeedDialEntry(contact.name, contact.number) }.getOrNull()
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = entry != null, role = Role.Button) {
                                if (entry != null) {
                                    focus.clearFocus()
                                    draftName = field(entry.name)
                                    draftNumber = field(entry.number)
                                    choosingContact = false
                                }
                            }.testTag("speed-dial-contact:${contact.id}:${contact.number}")
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ContactAvatar(contact.name, contact.photoUri, 40.dp, revision = contact.lastUpdatedTimestamp)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(contact.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(contact.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (entry == null) Text("This number cannot be used for speed dial.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                            SIcon(Symbol.CHEVRON, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                Text("Save one number for this key. You can change or remove it anytime.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val validation = runCatching { validatedSpeedDialEntry(draftName.text, draftNumber.text) }
                val valid = validation.getOrNull()
                OutlinedTextField(
                    value = draftName, onValueChange = { draftName = it; saveError = null }, enabled = !saving,
                    modifier = Modifier.fillMaxWidth().testTag("speed-dial-name"),
                    label = { Text("Name (optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { phoneFocus.requestFocus() }),
                    isError = draftName.text.trim().length > 512,
                )
                OutlinedTextField(
                    value = draftNumber, onValueChange = { draftNumber = it; saveError = null }, enabled = !saving,
                    modifier = Modifier.fillMaxWidth().focusRequester(phoneFocus).testTag("speed-dial-number"),
                    label = { Text("Phone number") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { valid?.let { persist(slot, it) } }),
                    isError = draftNumber.text.isNotEmpty() && valid == null,
                    supportingText = if (draftNumber.text.isNotEmpty() && valid == null) ({
                        Text(validation.exceptionOrNull()?.message ?: "Enter one phone number.")
                    }) else null,
                )
                OutlinedButton(
                    enabled = !saving,
                    onClick = { focus.clearFocus(); if (contactsAllowed) { query = ""; choosingContact = true } else onAllowContacts() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("speed-dial-choose-contact"),
                ) {
                    SIcon(Symbol.CONTACTS, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(if (contactsAllowed) "Choose saved contact" else "Allow contacts to choose a person")
                }
                saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (assignments[slot] != null) OutlinedButton(
                        enabled = !saving, onClick = { persist(slot, null) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("speed-dial-remove"),
                    ) { Text("Remove") }
                    Button(
                        onClick = { valid?.let { persist(slot, it) } },
                        enabled = !saving && valid != null,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("speed-dial-save"),
                    ) { Text("Save") }
                }
            }
        }
    }
}
