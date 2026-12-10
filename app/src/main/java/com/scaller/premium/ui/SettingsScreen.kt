package com.scaller.premium.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scaller.premium.BuildConfig
import com.scaller.premium.data.AppPreferences
import com.scaller.premium.data.AppSettings
import com.scaller.premium.data.NetworkSimDefaults
import com.scaller.premium.setup.AudioCapabilities
import com.scaller.premium.setup.DeviceAccess
import com.scaller.premium.telecom.DialerAccount

@Composable
fun SettingsScreen(
    access: DeviceAccess,
    settings: AppSettings,
    preferences: AppPreferences,
    audio: AudioCapabilities,
    onRole: () -> Unit,
    onCallPermission: () -> Unit,
    onContacts: () -> Unit,
    onHistory: () -> Unit,
    onNotifications: () -> Unit,
    onFullScreen: () -> Unit,
    onIncomingChannel: () -> Unit,
    onAppSettings: () -> Unit,
    onSimNetwork: () -> Unit,
    onHistoryChanges: () -> Unit,
    accounts: List<DialerAccount> = emptyList(),
    phoneStatePermission: Boolean = false,
    onPhoneStatePermission: () -> Unit = {},
    onChooseCallingSim: () -> Unit = {},
    onManageSpeedDial: () -> Unit = {},
    speedDialCount: Int = 0,
    onCarrierSettings: () -> Unit = {},
    networkSimDefaults: NetworkSimDefaults = NetworkSimDefaults(),
    onSmsSim: () -> Unit = {},
    onDataSim: () -> Unit = {},
    onManageTones: () -> Unit = {},
    screeningRoleGranted: Boolean = false,
    onRequestScreeningRole: () -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Your phone. Your way.", style = MaterialTheme.typography.headlineLarge)
        Text("Appearance, shortcuts and calling access.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        CallSetupSettings(access, onRole, onNotifications, onIncomingChannel, onFullScreen, onCallPermission)

        SectionLabel("SIM PREFERENCES")
        CallingSimSettingsCard(settings.callingSim, accounts, phoneStatePermission, onChooseCallingSim, onPhoneStatePermission)
        NetworkSimSettingsCard(networkSimDefaults, onSmsSim, onDataSim, onPhoneStatePermission)

        SectionLabel("INCOMING CALL DISPLAY")
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Caller name and number", style = MaterialTheme.typography.titleMedium)
                Text("A saved contact photo fills the incoming call screen. Choose which details appear above it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf(true to "Name + number", false to "Name only").forEach { (value, label) ->
                    Row(Modifier.fillMaxWidth().selectable(
                        selected = settings.showNumberWithName == value,
                        role = Role.RadioButton,
                        onClick = { preferences.showNumberWithName = value },
                    ).heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = settings.showNumberWithName == value, onClick = null)
                        Spacer(Modifier.width(10.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Text("Unknown or unsaved numbers still appear, so you can identify the caller.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionLabel("CALLER IDENTIFICATION")
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                ToggleSetting(
                    Symbol.SHIELD,
                    "Show caller identification",
                    "Display saved contact identity and available network number verification as separate labels.",
                    settings.showCallerIdentification,
                    { preferences.showCallerIdentification = it },
                )
                Text("This checks your own saved Contacts and Android Telecom details. " +
                    "A network-verified number does not prove who is speaking, and unknown does not mean spam.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionLabel("FULL-SCREEN CALLER POSTERS")
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("3D-style Caller Poster", style = MaterialTheme.typography.titleMedium)
                ToggleSetting(
                    Symbol.CONTACTS,
                    "3D cartoon when photo is missing",
                    "Show the blue headphone cartoon. The T-shirt uses A-Z from the saved caller name, or ? for unknown/private numbers. Real photos always take priority.",
                    settings.cartoonFallbackEnabled,
                    { preferences.cartoonFallbackEnabled = it },
                )
                Text("In Contacts, open a person to choose a poster and separate depth, focus and strength settings for that contact. Regular contact photos still work.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                ToggleSetting(Symbol.CONTACTS,
                    "Depth effect", "Soft background blur and subtle parallax motion; no photo upload.",
                    settings.callerPosterDepthEnabled,
                    { preferences.callerPosterDepthEnabled = it })
                Text("Photo focus", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("top" to "Top", "center" to "Center", "bottom" to "Bottom").forEach { (value,label) ->
                        FilterChip(selected = settings.callerPosterFocus == value,
                            onClick = { preferences.callerPosterFocus = value }, label = { Text(label) },
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp))
                    }
                }
                Text("Depth strength", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("subtle" to "Soft", "balanced" to "Balanced", "strong" to "Strong").forEach { (value,label) ->
                        FilterChip(selected = settings.callerPosterStrength == value,
                            onClick = { preferences.callerPosterStrength = value }, label = { Text(label) },
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp))
                    }
                }
                Text("This is a visual layered depth effect, not AI subject-cutout segmentation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionLabel("SMART SPAM & SCAM WARNINGS")
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Privacy-first incoming call warnings", style = MaterialTheme.typography.titleMedium)
                ToggleSetting(Symbol.SHIELD,
                    "Show suspected spam warnings",
                    "Show your own reports, available carrier verification and suspicious caller labels.",
                    settings.spamAlertsEnabled, { preferences.spamAlertsEnabled = it })
                SettingRow(Symbol.SHIELD,
                    "Caller ID / screening access",
                    if (screeningRoleGranted) "Enabled: Android may screen incoming calls with S Caller."
                    else "Optional Android role. The app never automatically blocks a call.",
                    screeningRoleGranted, onRequestScreeningRole)
                Text("Report a number from Recent Calls > Call history > ⋮ > Mark/report spam or scam. " +
                    "Choose Loan, Telemarketing or Suspected Scam. Reports stay on this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Beta: no online reputation database or trained AI model is connected yet. " +
                    "Unknown callers are NOT automatically labeled scams. Never trust a warning as proof.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SectionLabel("OUTGOING & ACTIVE CALL STYLE")
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Outgoing call screen", style = MaterialTheme.typography.titleMedium)
                Text("Choose a design for calls you make and calls already connected. Incoming calls keep their existing layout.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf(
                    Triple("photo", "Full Photo", "Full-screen saved contact photo with compact controls. No photo uses the usual fallback."),
                    Triple("glass", "Blue Glass", "Deep ocean-blue gradient, large name and clean lower controls. Works without a photo."),
                ).forEach { (value, label, description) ->
                    Row(Modifier.fillMaxWidth().selectable(
                        selected = settings.outgoingCallStyle == value, role = Role.RadioButton,
                        onClick = { preferences.outgoingCallStyle = value },
                    ).heightIn(min = 60.dp).testTag("outgoing-style:$value"),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = settings.outgoingCallStyle == value, onClick = null)
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(label, style = MaterialTheme.typography.titleSmall)
                            Text(description, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        SectionLabel("CALLER NAME SIZE")
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Caller name size", style = MaterialTheme.typography.titleMedium)
                Text("Default is larger and easy to read. Small and Large are available when you prefer a different size.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("small" to "Small", "default" to "Default", "large" to "Large").forEach { (value, label) ->
                        FilterChip(
                            selected = settings.callerNameSize == value,
                            onClick = { preferences.callerNameSize = value },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        )
                    }
                }
            }
        }

        SectionLabel("SOUNDS")
        SettingRow(Symbol.BELL, "Ringtones & message tones", "10 built-in 30-second ringtones · 5 message tones", null, onManageTones)

        SectionLabel("APPEARANCE")
        val appearances = listOf(
            AppearanceChoice("emerald", "Emerald", "AMOLED black", EmeraldGreen, Color.Black),
            AppearanceChoice("dark", "Blue AMOLED", "Deep dark", ElectricBlue, Color(0xFF101722)),
            AppearanceChoice("light", "Light", "Bright and clear", Color(0xFF0057BA), Color(0xFFF5F8FF)),
            AppearanceChoice("system", "System", "Follow your phone", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surfaceVariant),
        )
        appearances.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { choice -> AppearanceTile(choice, settings.appearance == choice.value, { preferences.appearance = choice.value }, Modifier.weight(1f)) }
            }
        }

        SectionLabel("GESTURES & CALL ALERTS")
        ToggleSetting(Symbol.PHONE, "Swipe to call or message", "Swipe right to call and left to message. Buttons stay available when off.", settings.swipeEnabled, { preferences.swipeEnabled = it })
        ToggleSetting(
            Symbol.FLIP, "Flip to silence",
            if (audio.flipSensorAvailable) "Place the phone face down to silence ringing. The call stays incoming." else "A compatible motion sensor is not available on this device.",
            settings.flipToSilence, { preferences.flipToSilence = it }, enabled = audio.flipSensorAvailable || settings.flipToSilence,
        )
        ToggleSetting(
            Symbol.VOLUME, "Announce saved caller names",
            when {
                !audio.textToSpeechEngineAvailable -> "Install a text-to-speech engine and an offline voice in your phone's settings."
                !access.contacts -> "Allow Contacts in Settings to announce saved names."
                else -> "Saved names with an offline voice for your phone's language. Android may block speech during SIM ringing. Silent during DND or another call."
            },
            settings.announceSavedName, { preferences.announceSavedName = it },
            enabled = (audio.textToSpeechEngineAvailable && access.contacts) || settings.announceSavedName,
        )

        SectionLabel("DIALPAD")
        SettingRow(
            Symbol.STAR, "Speed dial",
            "${speedDialCount.coerceIn(0, 8)} of 8 shortcuts · Hold 2–9 on an empty keypad.",
            null, onManageSpeedDial,
        )
        ToggleSetting(
            Symbol.KEYPAD, "Haptic feedback",
            "Light feedback on the number keys. Follows your phone's touch-vibration setting.",
            settings.keypadHaptics, { preferences.keypadHaptics = it },
        )
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SIcon(Symbol.HAND, color = MaterialTheme.colorScheme.primary)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text("One-handed keypad", style = MaterialTheme.typography.titleMedium)
                        Text("Bring the keys closer to either hand.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("off" to "Off", "left" to "Left", "right" to "Right").forEach { (value, label) ->
                        FilterChip(selected = settings.keypadHand == value, onClick = { preferences.keypadHand = value }, label = { Text(label) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    }
                }
            }
        }

        SectionLabel("MULTIPLE CALLS")
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Hold, switch and conference", style = MaterialTheme.typography.titleMedium)
                Text("Use Hold & answer for a waiting caller. Swap between calls or merge them when your SIM and carrier support it.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        SettingRow(Symbol.GROUP, "Call waiting & carrier settings", "Manage call waiting in your phone's calling settings", null, onCarrierSettings)

        SectionLabel("PERMISSIONS & PHONE SETTINGS")
        SettingRow(Symbol.CONTACTS, "Contacts", "Saved names, photos and Favorites", access.contacts, onContacts)
        SettingRow(Symbol.RECENTS, "Call history", "Recent, missed and outgoing calls", access.history, onHistory)
        SettingRow(Symbol.RECENTS, "Call history changes", "Allow deleting call entries after confirmation", access.historyWrite, onHistoryChanges)
        SettingRow(Symbol.SIM, "SIM & network settings", "Choose SIMs and manage mobile networks", null, onSimNetwork)

        SectionLabel("AUDIO CAPABILITIES")
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Your device's audio support", style = MaterialTheme.typography.titleMedium)
                CapabilityRow("Noise suppression", audio.noiseSuppressorAvailable)
                CapabilityRow("Acoustic echo cancellation", audio.acousticEchoCancelerAvailable)
                CapabilityRow("Automatic gain control", audio.automaticGainControlAvailable)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("Available to compatible VoIP apps. S Caller does not change SIM-call audio processing.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Cellular voice processing is controlled by Android, phone hardware and your carrier. This check does not open the microphone.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Use Audio during a call to choose an available output.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }

        OutlinedButton(onClick = onAppSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) { Text("Manage permissions & app settings") }
        Text("If access was declined more than once, enable it from app settings. Android may show an incoming-call banner while your phone is unlocked; tap it to open the call screen.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SIcon(Symbol.SHIELD, color = MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(10.dp))
            Text("Contacts are read on this phone", style = MaterialTheme.typography.labelLarge)
        }
        Text("Social shortcuts open the matching app or its official page. Telegram lookup depends on the person's privacy settings.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("S Caller Premium · ${BuildConfig.VERSION_NAME}\nNo account required.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 20.dp))
    }
}

/** Call-readiness controls live together in Settings, away from the call list. */
@Composable
private fun CallSetupSettings(
    access: DeviceAccess,
    onRole: () -> Unit,
    onNotifications: () -> Unit,
    onIncomingChannel: () -> Unit,
    onFullScreen: () -> Unit,
    onCallPermission: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            Modifier.fillMaxWidth().testTag("settings-call-setup")
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(role = Role.Button, onClickLabel = if (expanded) "Hide calling access" else "Review calling access") { expanded = !expanded },
            shape = RoundedCornerShape(22.dp), color = colors.primaryContainer,
        ) {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                SIcon(if (access.ready) Symbol.CHECK else Symbol.SHIELD, Modifier.size(28.dp), colors.onPrimaryContainer)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(if (access.ready) "Call setup complete" else "Finish call setup", style = MaterialTheme.typography.titleMedium, color = colors.onPrimaryContainer)
                    Text("Review incoming call alerts", style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer)
                }
                SIcon(Symbol.CHEVRON, Modifier.size(22.dp).rotate(if (expanded) 90f else 0f), colors.onPrimaryContainer)
            }
        }
        if (expanded) {
            SectionLabel("CALLING ACCESS")
            SettingRow(Symbol.PHONE, "Default phone app", "Receives and controls your calls", access.defaultPhone, onRole)
            SettingRow(Symbol.BELL, "Call notifications", "Incoming and ongoing call alerts", access.notifications, onNotifications)
            SettingRow(Symbol.BELL, "Incoming call alerts", "High-priority alerts and pop on screen", access.incomingChannel, onIncomingChannel)
            SettingRow(Symbol.LOCK, "Full-screen incoming calls", "Allow the call screen on the lock screen", access.fullScreen, onFullScreen)
            SettingRow(Symbol.SIM, "Calling permission", "Place calls using your SIM", access.calling, onCallPermission)
        }
    }
}

private data class AppearanceChoice(val value: String, val title: String, val detail: String, val accent: Color, val background: Color)

@Composable
private fun AppearanceTile(choice: AppearanceChoice, selected: Boolean, onSelect: () -> Unit, modifier: Modifier) {
    Surface(
        modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(choice.background), contentAlignment = Alignment.Center) { Box(Modifier.size(18.dp).clip(CircleShape).background(choice.accent)) }
                Spacer(Modifier.weight(1f))
                if (selected) SIcon(Symbol.CHECK, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
            }
            Text(choice.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(choice.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SectionLabel(text: String) = Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))

@Composable
private fun ToggleSetting(symbol: Symbol, title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
        Row(
            Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SIcon(symbol, color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}

@Composable
private fun SettingRow(symbol: Symbol, title: String, detail: String, enabled: Boolean?, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(onClick = onClick), color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
            SIcon(symbol, color = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(horizontal = 13.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (enabled == true) SIcon(Symbol.CHECK, color = MaterialTheme.colorScheme.secondary, description = "Enabled") else SIcon(Symbol.CHEVRON, color = MaterialTheme.colorScheme.primary, description = if (enabled == null) "Open" else "Set up")
        }
    }
}

@Composable
private fun CapabilityRow(title: String, available: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(if (available) "Available" else "Not reported", style = MaterialTheme.typography.labelSmall, color = if (available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
