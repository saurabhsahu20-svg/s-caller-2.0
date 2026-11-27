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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    Column(modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Make a call.", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.fillMaxWidth())
        Text("Find a saved name with the number keys.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp))
        OutlinedTextField(value = number, onValueChange = { value -> onNumber(value.filter { Character.digit(it, 10) in 0..9 || it in "+*#,; -()." }.take(100)) },
            modifier = Modifier.fillMaxWidth(), label = { Text("Phone number") },
            placeholder = { Text("Enter a number") }, textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, shape = RoundedCornerShape(20.dp))
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onChooseAccount, modifier = Modifier.weight(1f)) {
                SIcon(Symbol.SIM, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(accountLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(4.dp)); SIcon(Symbol.CHEVRON, Modifier.size(15.dp))
            }
            TextButton(onClick = { onNumber("") }, enabled = number.isNotEmpty()) { Text("Clear") }
        }

        if (number.count { Character.digit(it, 10) in 0..9 } >= 2) {
            if (!contactsAllowed) TextButton(onClick = onAllowContacts) { Text("Allow Contacts for name matching") }
            else if (matches.isEmpty()) Text("No matching saved contact", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            else {
                Text("${matches.size} matching numbers · tap to fill", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 156.dp)) {
                        items(matches, key = { "match:${it.id}:${it.number}" }) { contact ->
                            Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Use ${contact.name} number") { onPickMatch(contact) }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                ContactAvatar(contact.name, contact.photoUri, 36.dp, revision = contact.lastUpdatedTimestamp)
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text(contact.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(contact.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                SIcon(Symbol.CHEVRON, Modifier.size(16.dp), MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        val rows = listOf(listOf("1" to "", "2" to "ABC", "3" to "DEF"), listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"), listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"), listOf("*" to "", "0" to "+", "#" to ""))
        OneHandedKeypad(hand) {
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (digit, letters) ->
                        Column(Modifier.weight(1f).heightIn(min = 62.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surface)
                            .combinedClickable(onClick = { onNumber((number + digit).take(100)) }, onLongClick = if (digit == "0") ({ onNumber((number + "+").take(100)) }) else null)
                            .padding(vertical = 7.dp).semantics { contentDescription = when (digit) { "*" -> "Star"; "#" -> "Hash"; "0" -> "Zero, hold for plus"; else -> "$digit $letters" } },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(digit, fontSize = 29.sp, fontWeight = FontWeight.Normal, lineHeight = 32.sp)
                            if (letters.isNotEmpty()) Text(letters, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onCall, enabled = keypadCallReady(number), modifier = Modifier.weight(1f).heightIn(min = 58.dp), shape = RoundedCornerShape(22.dp)) {
                    SIcon(Symbol.PHONE, Modifier.size(22.dp)); Spacer(Modifier.width(10.dp)); Text("Call", fontSize = 18.sp)
                }
                Box(Modifier.size(58.dp).clip(RoundedCornerShape(22.dp))
                    .combinedClickable(onClick = { onNumber(number.dropLast(1)) }, onLongClick = { onNumber("") })
                    .semantics { contentDescription = "Delete digit; hold to clear number" }, contentAlignment = Alignment.Center) { SIcon(Symbol.BACKSPACE, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DialerShortcut(Symbol.MESSAGE, "Message", keypadMessageReady(number), onMessage, Modifier.weight(1f))
            DialerShortcut(Symbol.WHATSAPP, "WhatsApp", keypadSocialReady(number), onWhatsApp, Modifier.weight(1f))
            DialerShortcut(Symbol.TELEGRAM, "Telegram", keypadSocialReady(number), onTelegram, Modifier.weight(1f))
        }
        Text("Messaging shortcuts need a complete phone number. Calls use your mobile network.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp, bottom = 14.dp))
    }
}

@Composable
private fun DialerShortcut(symbol: Symbol, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Column(modifier.heightIn(min = 62.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = "$label typed number" }
        .padding(vertical = 9.dp, horizontal = 3.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f)
        SIcon(symbol, Modifier.size(22.dp), color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
