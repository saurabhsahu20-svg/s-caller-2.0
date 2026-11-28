package com.scaller.premium.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.data.keypadCallReady
import com.scaller.premium.data.keypadMessageReady
import com.scaller.premium.data.keypadSocialReady

private data class KeypadMatchPicker(val number: String, val contacts: List<ContactEntry>)

/** Result changes never resize the reserved preview or choose a recipient automatically. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DialerKeypad(
    number: String,
    onNumber: (String) -> Unit,
    onCall: () -> Unit,
    hand: String,
    matches: List<ContactEntry>,
    onPickMatch: (ContactEntry) -> Unit,
    contactsAllowed: Boolean,
    onAllowContacts: () -> Unit,
    accountLabel: String,
    onChooseAccount: () -> Unit,
    onMessage: () -> Unit,
    onWhatsApp: () -> Unit,
    onTelegram: () -> Unit,
    onCallMatch: (ContactEntry) -> Unit,
    onSearchContacts: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    val fontScale = LocalDensity.current.fontScale
    var picker by remember { mutableStateOf<KeypadMatchPicker?>(null) }
    var editingNumber by rememberSaveable { mutableStateOf(false) }
    var numberDraft by rememberSaveable { mutableStateOf("") }
    var moreActions by rememberSaveable { mutableStateOf(false) }

    // A picker belongs to one typed number and one permission state. Its rows are
    // a snapshot, so a later contact query cannot move another number under a tap.
    LaunchedEffect(number, contactsAllowed) {
        if (!contactsAllowed || picker?.number != number) picker = null
    }

    fun editNumber() {
        numberDraft = number
        editingNumber = true
    }
    fun changeNumber(value: String) {
        focus.clearFocus()
        onNumber(value)
    }
    fun appendDigit(value: String) {
        // An imported draft may already exceed the keypad entry limit. Do not
        // turn it into a different address by truncating it after another tap.
        if (number.length < 100) changeNumber(number + value)
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val numberHeight = if (fontScale > 1.3f) 96.dp else 76.dp
        // Reserve four 48dp key rows before offering the full preview/shortcuts.
        val compact = maxHeight < numberHeight + 484.dp || fontScale > 1.5f
        val enoughDigits = number.codePoints().filter { Character.digit(it, 10) in 0..9 }.count() >= 2 && number.none { it in "*#,;" }
        val visibleMatches = if (contactsAllowed && enoughDigits) matches else emptyList()
        val matchLabel = when {
            !contactsAllowed -> "Allow contacts"
            !enoughDigits -> "Find contact"
            visibleMatches.isEmpty() -> "No matches"
            else -> "${visibleMatches.size} matches"
        }
        val matchDescription = if (contactsAllowed) "Show matching contacts" else "Allow contacts for matching"
        fun showMatches() {
            focus.clearFocus()
            if (!contactsAllowed) onAllowContacts()
            else picker = KeypadMatchPicker(number, visibleMatches.toList())
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The custom keypad owns normal entry. Editing/pasting uses a separate
            // dialog, keeping a second keyboard from resizing the live dialpad.
            OutlinedTextField(
                value = number,
                onValueChange = {},
                readOnly = true,
                modifier = Modifier.fillMaxWidth().height(numberHeight).testTag("dialer-number"),
                label = { Text("Phone number", style = MaterialTheme.typography.labelSmall) },
                placeholder = { Text("Enter a number", style = MaterialTheme.typography.titleMedium) },
                textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center),
                singleLine = true,
                shape = RoundedCornerShape(20.dp),
                leadingIcon = {
                    IconButton(onClick = { changeNumber("") }, enabled = number.isNotEmpty()) {
                        SIcon(Symbol.CLOSE, description = "Clear number")
                    }
                },
                trailingIcon = {
                    TextButton(onClick = ::editNumber, modifier = Modifier.semantics { contentDescription = "Edit phone number" }) { Text("Edit") }
                },
            )
            Row(
                Modifier.fillMaxWidth().height(48.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { focus.clearFocus(); onChooseAccount() }, modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(horizontal = 6.dp)) {
                    SIcon(Symbol.SIM, Modifier.size(18.dp)); Spacer(Modifier.width(5.dp))
                    Text(accountLabel, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(3.dp)); SIcon(Symbol.CHEVRON, Modifier.size(14.dp))
                }
                TextButton(
                    onClick = { focus.clearFocus(); onSearchContacts() },
                    modifier = Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = "Search contacts by name" },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) {
                    SIcon(Symbol.SEARCH, Modifier.size(18.dp)); Spacer(Modifier.width(5.dp))
                    Text("Name search", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            // Height depends only on the viewport, never the number of results.
            // Compact windows retain all digit keys and open results in the picker.
            Surface(Modifier.fillMaxWidth().height(if (compact) 48.dp else 80.dp).testTag("dialer-match-preview"), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                if (compact) {
                    TextButton(
                        onClick = ::showMatches,
                        enabled = !contactsAllowed || visibleMatches.isNotEmpty(),
                        modifier = Modifier.fillMaxSize().semantics { contentDescription = matchDescription },
                    ) {
                        Text(matchLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.weight(1f)); SIcon(Symbol.CHEVRON, Modifier.size(18.dp))
                    }
                } else {
                    val contact = visibleMatches.firstOrNull()
                    // Replacing a preview cancels an old pressed target rather
                    // than delivering its release to a different contact.
                    key(number, contact?.id, contact?.number) {
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            if (contact != null) Column(
                                Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button, onClickLabel = "Use ${contact.name} number") { focus.clearFocus(); onPickMatch(contact) }.padding(horizontal = 12.dp),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(contact.name.ifBlank { contact.number }, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(contact.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else Text(
                                when { !contactsAllowed -> "Match saved names and numbers"; !enoughDigits -> "Type two digits to see matches"; else -> "Keep typing or search by name" },
                                modifier = Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            if (contact != null) IconButton(
                                onClick = { focus.clearFocus(); onCallMatch(contact) },
                                enabled = keypadCallReady(contact.number),
                                modifier = Modifier.size(48.dp).testTag("dialer-match-call").semantics { contentDescription = "Call ${contact.name}, ${contact.number}" },
                            ) { SIcon(Symbol.PHONE, color = MaterialTheme.colorScheme.primary) }
                            else Spacer(Modifier.width(48.dp))
                            TextButton(
                                onClick = ::showMatches,
                                enabled = !contactsAllowed || visibleMatches.isNotEmpty(),
                                modifier = Modifier.width(72.dp).fillMaxHeight().semantics { contentDescription = matchDescription },
                                contentPadding = PaddingValues(horizontal = 4.dp),
                            ) { Text(matchLabel, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OneHandedKeypad(hand, Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.fillMaxSize()) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().testTag("dialer-keypad-viewport"), contentAlignment = Alignment.BottomCenter) {
                        val keyHeight = ((maxHeight - 18.dp) / 4).coerceIn(48.dp, 76.dp)
                        val digitSize = ((keyHeight.value - 8f) / fontScale / 1.15f).coerceIn(18f, 28f)
                        val showLetters = keyHeight.value >= ((digitSize * 1.15f + 14f) * fontScale + 6f)
                        val rows = listOf(
                            listOf("1" to "", "2" to "ABC", "3" to "DEF"),
                            listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
                            listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
                            listOf("*" to "", "0" to "+", "#" to ""),
                        )
                        // Very short/landscape windows scroll only the digit grid;
                        // Call and backspace remain pinned below it.
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            rows.forEach { row ->
                                Row(Modifier.fillMaxWidth().height(keyHeight), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    row.forEach { (digit, letters) ->
                                        Column(
                                            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp))
                                                .background(MaterialTheme.colorScheme.surface)
                                                .combinedClickable(
                                                    role = Role.Button,
                                                    onClick = { appendDigit(digit) },
                                                    onLongClick = if (digit == "0") ({ appendDigit("+") }) else null,
                                                )
                                                .semantics { contentDescription = when (digit) { "*" -> "Star"; "#" -> "Hash"; "0" -> "Zero, hold for plus"; else -> "$digit $letters" } }
                                                .testTag("dialer-key-$digit"),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                        ) {
                                            Text(digit, fontSize = digitSize.sp, fontWeight = FontWeight.Normal, lineHeight = (digitSize * 1.15f).sp)
                                            if (showLetters && letters.isNotEmpty()) Text(letters, fontSize = 10.sp, lineHeight = 14.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { focus.clearFocus(); onCall() }, enabled = keypadCallReady(number), modifier = Modifier.weight(1f).fillMaxHeight().testTag("dialer-call"), shape = RoundedCornerShape(20.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                            SIcon(Symbol.PHONE, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("Call", fontSize = 17.sp, maxLines = 1)
                        }
                        Box(
                            Modifier.size(56.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface)
                                .combinedClickable(role = Role.Button, onClick = { changeNumber(number.dropLast(1)) }, onLongClick = { changeNumber("") })
                                .semantics { contentDescription = "Delete digit; hold to clear number" }.testTag("dialer-backspace"),
                            contentAlignment = Alignment.Center,
                        ) { SIcon(Symbol.BACKSPACE, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (compact) IconButton(onClick = { focus.clearFocus(); moreActions = true }, modifier = Modifier.width(52.dp).fillMaxHeight().semantics { contentDescription = "More number actions" }) {
                            SIcon(Symbol.MORE, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            if (!compact) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialerShortcut(Symbol.MESSAGE, "Message", keypadMessageReady(number), onMessage, Modifier.weight(1f))
                    DialerShortcut(Symbol.WHATSAPP, "WhatsApp", keypadSocialReady(number), onWhatsApp, Modifier.weight(1f))
                    DialerShortcut(Symbol.TELEGRAM, "Telegram", keypadSocialReady(number), onTelegram, Modifier.weight(1f))
                }
            }
        }
    }

    picker?.let { selected ->
        AlertDialog(
            onDismissRequest = { picker = null },
            title = { Text("Choose a number") },
            text = {
                Column {
                    Text("Tap a name to fill the keypad, or its phone button to call.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 10.dp))
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).testTag("dialer-match-picker")) {
                        items(selected.contacts, key = { "match:${it.id}:${it.number}" }) { contact ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Row(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Use ${contact.name} number") { picker = null; onPickMatch(contact) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    ContactAvatar(contact.name, contact.photoUri, 36.dp, revision = contact.lastUpdatedTimestamp)
                                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                        Text(contact.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(contact.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                IconButton(onClick = { picker = null; onCallMatch(contact) }, enabled = keypadCallReady(contact.number), modifier = Modifier.semantics { contentDescription = "Call ${contact.name}, ${contact.number}" }) { SIcon(Symbol.PHONE, color = MaterialTheme.colorScheme.primary) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picker = null }) { Text("Close") } },
        )
    }

    if (editingNumber) {
        val editorFocus = remember { FocusRequester() }
        val draftValid = numberDraft.isEmpty() || (numberDraft.length <= 100 && keypadCallReady(numberDraft))
        AlertDialog(
            onDismissRequest = { editingNumber = false },
            title = { Text("Edit number") },
            text = {
                LaunchedEffect(Unit) { editorFocus.requestFocus() }
                OutlinedTextField(
                    // Keep pasted content intact so validation cannot silently
                    // turn an unsupported address into another phone number.
                    value = numberDraft, onValueChange = { numberDraft = it },
                    label = { Text("Phone number") }, singleLine = true,
                    isError = !draftValid,
                    supportingText = if (!draftValid) ({ Text("Use a phone number or service code, up to 100 characters.") }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth().focusRequester(editorFocus).testTag("dialer-number-editor"),
                )
            },
            confirmButton = { TextButton(onClick = { editingNumber = false; changeNumber(numberDraft) }, enabled = draftValid) { Text("Use number") } },
            dismissButton = { TextButton(onClick = { editingNumber = false }) { Text("Cancel") } },
        )
    }

    if (moreActions) AlertDialog(
        onDismissRequest = { moreActions = false },
        title = { Text("Number actions") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { moreActions = false; onMessage() }, enabled = keypadMessageReady(number), modifier = Modifier.fillMaxWidth()) { SIcon(Symbol.MESSAGE); Spacer(Modifier.width(8.dp)); Text("Message") }
                OutlinedButton(onClick = { moreActions = false; onWhatsApp() }, enabled = keypadSocialReady(number), modifier = Modifier.fillMaxWidth()) { SIcon(Symbol.WHATSAPP); Spacer(Modifier.width(8.dp)); Text("WhatsApp") }
                OutlinedButton(onClick = { moreActions = false; onTelegram() }, enabled = keypadSocialReady(number), modifier = Modifier.fillMaxWidth()) { SIcon(Symbol.TELEGRAM); Spacer(Modifier.width(8.dp)); Text("Telegram") }
            }
        },
        confirmButton = { TextButton(onClick = { moreActions = false }) { Text("Close") } },
    )
}

@Composable
private fun DialerShortcut(symbol: Symbol, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$label typed number" }.padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f)
        SIcon(symbol, Modifier.size(18.dp), color)
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
