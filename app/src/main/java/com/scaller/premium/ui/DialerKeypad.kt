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

private fun cleanKeypadInput(value: String): String = value.filter {
    Character.digit(it, 10) in 0..9 || it in "+*#,; -().\u00a0\u202f"
}.take(100)

/** Results never enter the keypad's layout or replace its number without an explicit choice. */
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

    BoxWithConstraints(modifier.fillMaxSize()) {
        val compact = maxHeight < 560.dp || fontScale > 1.5f
        val numberHeight = if (fontScale > 1.3f) 96.dp else 76.dp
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
                val enoughDigits = number.count { Character.digit(it, 10) in 0..9 } >= 2
                TextButton(
                    onClick = {
                        focus.clearFocus()
                        if (!contactsAllowed) onAllowContacts()
                        else picker = KeypadMatchPicker(number, matches.toList())
                    },
                    enabled = !contactsAllowed || (enoughDigits && matches.isNotEmpty()),
                    modifier = Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = if (contactsAllowed) "Show matching contacts" else "Allow contacts for matching" },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) {
                    SIcon(Symbol.SEARCH, Modifier.size(18.dp)); Spacer(Modifier.width(5.dp))
                    Text(
                        when {
                            !contactsAllowed -> "Allow contacts"
                            !enoughDigits -> "Find contact"
                            matches.isEmpty() -> "No matches"
                            else -> "${matches.size} matches"
                        },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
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
                                                    onClick = { changeNumber((number + digit).take(100)) },
                                                    onLongClick = if (digit == "0") ({ changeNumber((number + "+").take(100)) }) else null,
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
                        if (compact) TextButton(onClick = { focus.clearFocus(); moreActions = true }, modifier = Modifier.width(52.dp).fillMaxHeight().semantics { contentDescription = "More number actions" }, contentPadding = PaddingValues(0.dp)) {
                            Text("More", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    Text("Select a saved number to fill the keypad.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 10.dp))
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        items(selected.contacts, key = { "match:${it.id}:${it.number}" }) { contact ->
                            Row(
                                Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Use ${contact.name} number") {
                                    picker = null
                                    onPickMatch(contact)
                                }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ContactAvatar(contact.name, contact.photoUri, 36.dp, revision = contact.lastUpdatedTimestamp)
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text(contact.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(contact.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                SIcon(Symbol.CHEVRON, Modifier.size(16.dp), MaterialTheme.colorScheme.primary)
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
        AlertDialog(
            onDismissRequest = { editingNumber = false },
            title = { Text("Edit number") },
            text = {
                LaunchedEffect(Unit) { editorFocus.requestFocus() }
                OutlinedTextField(
                    value = numberDraft, onValueChange = { numberDraft = cleanKeypadInput(it) },
                    label = { Text("Phone number") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth().focusRequester(editorFocus).testTag("dialer-number-editor"),
                )
            },
            confirmButton = { TextButton(onClick = { editingNumber = false; changeNumber(numberDraft) }) { Text("Use number") } },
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
