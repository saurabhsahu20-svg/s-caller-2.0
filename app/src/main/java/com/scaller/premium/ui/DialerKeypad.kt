package com.scaller.premium.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.data.SpeedDialEntry
import com.scaller.premium.data.canSavePhoneNumber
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
    speedDialAssignments: Map<Int, SpeedDialEntry> = emptyMap(),
    onSpeedDial: (Int) -> Unit = {},
    onManageSpeedDial: () -> Unit = {},
    onPasteNumber: () -> Unit = {},
    onSaveNumber: () -> Unit = {},
    onRedial: () -> Unit = {},
    redialAvailable: Boolean = false,
    keypadHaptics: Boolean = true,
) {
    val focus = LocalFocusManager.current
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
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
    // An external dial intent must not substitute a new number underneath an
    // already open save/message action. Its menu is tied to the visible draft.
    LaunchedEffect(number) { moreActions = false }

    fun keyFeedback(held: Boolean = false) {
        if (keypadHaptics) view.performHapticFeedback(
            if (held) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.VIRTUAL_KEY,
        )
    }
    fun editNumber() {
        numberDraft = number
        editingNumber = true
    }
    fun changeNumber(value: String) {
        focus.clearFocus()
        onNumber(value)
    }
    fun appendDigit(value: String, held: Boolean = false) {
        // An imported draft may already exceed the keypad entry limit. Do not
        // turn it into a different address by truncating it after another tap.
        if (number.length < 100) {
            keyFeedback(held)
            changeNumber(number + value)
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val numberHeight = if (fontScale > 1.3f) 96.dp else 76.dp
        // Reserve four 48dp key rows before offering the full preview/shortcuts.
        val compact = maxHeight < numberHeight + 484.dp || fontScale > 1.5f
        val enoughDigits = number.codePoints().filter { Character.digit(it, 10) in 0..9 }.count() >= 2 && number.none { it in "*#,;" }
        val visibleMatches = if (contactsAllowed && enoughDigits) matches else emptyList()
        val matchLabel = when {
            number.isEmpty() -> if (speedDialAssignments.isEmpty()) "Set up" else "Speed dial"
            !contactsAllowed -> "Allow contacts"
            !enoughDigits -> "Find contact"
            visibleMatches.isEmpty() -> "No matches"
            else -> "${visibleMatches.size} matches"
        }
        val matchDescription = when {
            number.isEmpty() -> "Manage speed dial"
            contactsAllowed -> "Show matching contacts"
            else -> "Allow contacts for matching"
        }
        fun showMatches() {
            focus.clearFocus()
            if (number.isEmpty()) onManageSpeedDial()
            else if (!contactsAllowed) onAllowContacts()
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
                textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center, letterSpacing = .5.sp),
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surface,
                    unfocusedContainerColor = colors.surface,
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = colors.outlineVariant,
                ),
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
                        enabled = number.isEmpty() || !contactsAllowed || visibleMatches.isNotEmpty(),
                        modifier = Modifier.fillMaxSize().semantics { contentDescription = matchDescription },
                    ) {
                        Text(if (number.isEmpty()) "Hold 2–9 for speed dial" else matchLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                                when { number.isEmpty() -> "Hold 2–9 for speed dial"; !contactsAllowed -> "Match saved names and numbers"; !enoughDigits -> "Type two digits to see matches"; else -> "Keep typing or search by name" },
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
                                enabled = number.isEmpty() || !contactsAllowed || visibleMatches.isNotEmpty(),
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
                                        val slot = digit.toIntOrNull()?.takeIf { it in 2..9 }
                                        val assignment = slot?.let(speedDialAssignments::get)
                                        val showAssignment = number.isEmpty() && assignment != null
                                        val showName = showAssignment && keyHeight >= 66.dp && fontScale <= 1.15f
                                        val keyShape = RoundedCornerShape(24.dp)
                                        // A press cannot be retargeted to a newly assigned person or
                                        // converted to speed dial after the draft changes mid-gesture.
                                        key(digit, number.isEmpty(), assignment) {
                                            Box(
                                                Modifier.weight(1f).fillMaxHeight().clip(keyShape)
                                                    .background(Brush.verticalGradient(listOf(
                                                        if (showAssignment) colors.primaryContainer else colors.surfaceVariant,
                                                        colors.surface,
                                                    )))
                                                    .border(1.dp, if (showAssignment) colors.primary.copy(alpha = .35f) else colors.outlineVariant.copy(alpha = .65f), keyShape)
                                                    .combinedClickable(
                                                        role = Role.Button,
                                                        hapticFeedbackEnabled = false,
                                                        onClick = { appendDigit(digit) },
                                                        onLongClickLabel = when {
                                                            digit == "0" -> "Enter plus"
                                                            slot != null && number.isEmpty() && assignment != null -> "Call ${assignment.name.ifBlank { assignment.number }} with speed dial $slot"
                                                            slot != null && number.isEmpty() -> "Set up speed dial $slot"
                                                            else -> null
                                                        },
                                                        onLongClick = when {
                                                            digit == "0" -> ({ appendDigit("+", held = true) })
                                                            // Consume a held digit on a populated draft; it must
                                                            // neither append on release nor call an unrelated slot.
                                                            slot != null -> ({
                                                                if (number.isEmpty()) {
                                                                    keyFeedback(held = true)
                                                                    focus.clearFocus()
                                                                    onSpeedDial(slot)
                                                                }
                                                            })
                                                            else -> null
                                                        },
                                                    )
                                                    .semantics {
                                                        contentDescription = when (digit) { "*" -> "Star"; "#" -> "Hash"; "0" -> "Zero, hold for plus"; else -> "$digit $letters" }
                                                        if (showAssignment && assignment != null) stateDescription = "Speed dial ${assignment.name.ifBlank { assignment.number }}"
                                                    }
                                                    .testTag("dialer-key-$digit"),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                                    Text(digit, fontSize = digitSize.sp, fontWeight = FontWeight.Medium, lineHeight = (digitSize * 1.15f).sp)
                                                    if (showLetters && letters.isNotEmpty()) Text(letters, fontSize = 10.sp, lineHeight = 14.sp, color = colors.onSurfaceVariant)
                                                    if (showName) Text(
                                                        assignment?.name.orEmpty().ifBlank { assignment?.number.orEmpty() },
                                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                                                        fontSize = 9.sp, lineHeight = 12.sp, color = colors.primary,
                                                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                                    )
                                                }
                                                if (showAssignment && !showName) Box(
                                                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(4.dp)
                                                        .clip(RoundedCornerShape(50)).background(colors.primary),
                                                )
                                            }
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
                                .combinedClickable(
                                    role = Role.Button, enabled = number.isNotEmpty(), hapticFeedbackEnabled = false,
                                    onClick = { keyFeedback(); changeNumber(number.dropLast(1)) },
                                    onLongClick = { keyFeedback(held = true); changeNumber("") },
                                )
                                .semantics { contentDescription = "Delete digit; hold to clear number" }.testTag("dialer-backspace"),
                            contentAlignment = Alignment.Center,
                        ) { SIcon(Symbol.BACKSPACE, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        FilledTonalIconButton(
                            onClick = { focus.clearFocus(); moreActions = true },
                            modifier = Modifier.size(52.dp).testTag("dialer-more-actions").semantics { contentDescription = "More number actions" },
                            shape = RoundedCornerShape(20.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = colors.surfaceVariant),
                        ) {
                            SIcon(Symbol.MORE, color = colors.primary)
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

    if (moreActions) key(number) {
        fun choose(action: () -> Unit) {
            moreActions = false
            focus.clearFocus()
            action()
        }
        AlertDialog(
            onDismissRequest = { moreActions = false },
            title = { Text("Number actions") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()).testTag("dialer-number-actions"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Keep the existing compact-screen actions at the top. Extra
                    // utilities scroll inside this dialog, never push the keypad.
                    NumberAction(Symbol.MESSAGE, "Message", keypadMessageReady(number)) { choose(onMessage) }
                    NumberAction(Symbol.WHATSAPP, "WhatsApp", keypadSocialReady(number)) { choose(onWhatsApp) }
                    NumberAction(Symbol.TELEGRAM, "Telegram", keypadSocialReady(number)) { choose(onTelegram) }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = colors.outlineVariant)
                    NumberAction(Symbol.COPY, "Paste number") { choose(onPasteNumber) }
                    NumberAction(Symbol.CONTACTS, "Save to contacts", canSavePhoneNumber(number)) { choose(onSaveNumber) }
                    NumberAction(Symbol.STAR, "Speed dial") { choose(onManageSpeedDial) }
                    NumberAction(Symbol.RECENTS, "Last outgoing number", redialAvailable) { choose(onRedial) }
                }
            },
            confirmButton = { TextButton(onClick = { moreActions = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun NumberAction(symbol: Symbol, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        SIcon(symbol, Modifier.size(20.dp), color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f))
        Spacer(Modifier.width(12.dp))
        Text(label, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DialerShortcut(symbol: Symbol, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f), RoundedCornerShape(16.dp))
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
