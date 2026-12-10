package com.scaller.premium.ui

import android.provider.CallLog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.data.RecentCall
import java.text.DateFormat
import java.util.Date

@Composable
fun ContactCard(
    contact: ContactEntry,
    favorite: Boolean,
    numberCount: Int,
    swipeEnabled: Boolean,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onDetails: () -> Unit,
    onEditPhoto: () -> Unit,
    onFavorite: () -> Unit,
    onWhatsApp: () -> Unit,
    onTelegram: () -> Unit,
) {
    val title = contact.name.ifBlank { contact.number }
    SwipeActionRow(
        label = title, onCall = onCall, onMessage = onMessage,
        enabled = contact.number.isNotBlank(), swipeEnabled = swipeEnabled,
        onTap = onDetails, onTapLabel = "Open contact details for $title",
    ) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
            Row(Modifier.padding(start = 14.dp, top = 14.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "Edit photo in Contacts", onClick = onEditPhoto)
                        .semantics { contentDescription = "Edit photo for $title in Contacts" },
                ) {
                    ContactAvatar(title, contact.photoUri, 56.dp, revision = contact.lastUpdatedTimestamp)
                    Box(Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                        SIcon(Symbol.CAMERA, Modifier.size(13.dp), MaterialTheme.colorScheme.onPrimary)
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(contact.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (numberCount > 1) Text("$numberCount numbers", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                IconToggleButton(checked = favorite, onCheckedChange = { onFavorite() }) {
                    SIcon(
                        if (favorite) Symbol.STAR_FILLED else Symbol.STAR,
                        color = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        description = if (favorite) "Remove $title from Favorites" else "Add $title to Favorites",
                    )
                }
            }
            ContactShortcuts(title, onCall, onMessage, onWhatsApp, onTelegram)
        }
    }
}

@Composable
fun RecentCard(
    call: RecentCall,
    swipeEnabled: Boolean,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onWhatsApp: () -> Unit,
    onTelegram: () -> Unit,
) {
    val missed = call.type == CallLog.Calls.MISSED_TYPE
    val typeColor = historyTypeColor(call.type)
    val title = call.name.ifBlank { call.number.ifBlank { "Private number" } }
    val type = when (call.type) {
        CallLog.Calls.INCOMING_TYPE -> "Incoming"
        CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
        CallLog.Calls.MISSED_TYPE -> "Missed"
        CallLog.Calls.REJECTED_TYPE -> "Declined"
        CallLog.Calls.BLOCKED_TYPE -> "Blocked"
        else -> "Call"
    }
    SwipeActionRow(
        label = title, onCall = onCall, onMessage = onMessage,
        enabled = call.number.isNotBlank(), swipeEnabled = swipeEnabled,
    ) {
        Column(Modifier.fillMaxWidth().background(typeColor.copy(alpha = .085f).compositeOver(MaterialTheme.colorScheme.surface))) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                ContactAvatar(title, size = 50.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold, fontSize = 17.sp), color = typeColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (call.number.isNotBlank() && call.number != title) Text(call.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SIcon(if (missed) Symbol.MISSED else if (call.type == CallLog.Calls.OUTGOING_TYPE) Symbol.OUTGOING else Symbol.INCOMING, Modifier.size(21.dp), typeColor)
                        Spacer(Modifier.width(5.dp))
                        Text("$type · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(call.timestamp))}", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = typeColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (call.number.isNotBlank()) ContactShortcuts(title, onCall, onMessage, onWhatsApp, onTelegram)
        }
    }
}

@Composable
private fun ContactShortcuts(label: String, onCall: () -> Unit, onMessage: () -> Unit, onWhatsApp: () -> Unit, onTelegram: () -> Unit) {
    val lightSurface = MaterialTheme.colorScheme.surface.luminance() > .5f
    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Shortcut(Symbol.WHATSAPP, "WhatsApp", label, if (lightSurface) Color(0xFF087A47) else Color(0xFF39C984), onWhatsApp, Modifier.weight(1f))
        Shortcut(Symbol.TELEGRAM, "Telegram", label, if (lightSurface) Color(0xFF006CA8) else Color(0xFF59B9F5), onTelegram, Modifier.weight(1f))
        Shortcut(Symbol.MESSAGE, "Message", label, MaterialTheme.colorScheme.primary, onMessage, Modifier.weight(1f))
        Shortcut(Symbol.PHONE, "Call", label, MaterialTheme.colorScheme.primary, onCall, Modifier.weight(1f))
    }
}

@Composable
private fun Shortcut(symbol: Symbol, title: String, person: String, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$title $person" }
            .padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        SIcon(symbol, Modifier.size(20.dp), color)
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}
