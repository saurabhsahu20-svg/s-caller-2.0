package com.scaller.premium.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.data.CallerPosterOptions
import com.scaller.premium.data.ContactNumberDeleteRequest

/** Read-only presentation. Edit/delete callbacks belong to the activity's guarded flow. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactDetailsSheet(
    contact: ContactEntry,
    numbers: List<ContactEntry>,
    onCall: (String) -> Unit,
    onMessage: (String) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMerge: () -> Unit = {},
    onAddNumber: () -> Unit = {},
    onRemoveNumber: (ContactEntry) -> Unit = {},
    onDismiss: () -> Unit,
    busy: Boolean = false,
    errorMessage: String? = null,
    onChoosePoster: () -> Unit = {},
    onClearPoster: () -> Unit = {},
    hasCustomPoster: Boolean = false,
    posterOptions: CallerPosterOptions = CallerPosterOptions(),
    onPosterOptions: (CallerPosterOptions) -> Unit = {},
) {
    val title = contact.name.ifBlank { contact.number.ifBlank { "Saved contact" } }
    val shownNumbers = remember(contact, numbers) {
        (listOf(contact) + numbers.filter { it.id == contact.id })
            .filter { it.number.isNotBlank() }
            .distinctBy { it.number.filterNot(Char::isWhitespace) }
    }
    val currentlyBusy by rememberUpdatedState(busy)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { value -> value != SheetValue.Hidden || !currentlyBusy },
    )
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        ContactDetailsSystemBars()
        Column(Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .86f).dp)
            .testTag("contact-details-sheet")) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Contact details", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.testTag("contact-details-close")) {
                    SIcon(Symbol.CLOSE, description = "Close contact details")
                }
            }
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ContactAvatar(title, contact.photoUri, 88.dp, revision = contact.lastUpdatedTimestamp)
                    Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().testTag("contact-details-name"))
                    Text(if (shownNumbers.size == 1) "1 saved number" else "${shownNumbers.size} saved numbers",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                shownNumbers.forEach { entry ->
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth().testTag("contact-details-number:${entry.number}")) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(entry.number, style = MaterialTheme.typography.titleLarge)
                            ContactNumberActions(entry.number, busy, onCall, onMessage)
                            // Remove exactly one Phone Data row, never the aggregate contact.
                            if (shownNumbers.size > 1 && entry.phoneDataId > 0) {
                                OutlinedButton(onClick = { onRemoveNumber(entry) }, enabled = !busy,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .testTag("contact-details-remove-number:${entry.phoneDataId}"),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error)) {
                                    Text("Remove this number only")
                                }
                            }
                        }
                    }
                }
                if (shownNumbers.isEmpty()) Text("No phone number is saved for this contact.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider(Modifier.padding(vertical = 2.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Full-screen caller poster", style = MaterialTheme.typography.titleMedium)
                        Text(if (hasCustomPoster) "Your custom poster is selected for this contact."
                            else "Use this contact's photo by default, or choose a unique full-screen poster.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FilledTonalButton(onClick = onChoosePoster, enabled = !busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("choose-caller-poster")) {
                            Text(if (hasCustomPoster) "Change caller poster" else "Choose caller poster photo")
                        }
                        if (hasCustomPoster) TextButton(onClick = onClearPoster, enabled = !busy,
                            modifier = Modifier.testTag("clear-caller-poster")) {
                            Text("Remove custom poster · use contact photo")
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text("Depth effect for this contact", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(null to "Default", true to "On", false to "Off").forEach { (value, label) ->
                                FilterChip(
                                    selected = posterOptions.depthEnabled == value,
                                    onClick = { onPosterOptions(posterOptions.copy(depthEnabled = value)) },
                                    enabled = !busy,
                                    label = { Text(label) },
                                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                                        .testTag("poster-depth:${value ?: "default"}")
                                )
                            }
                        }
                        Text("Photo focus", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("top" to "Top", "center" to "Center", "bottom" to "Bottom")
                                .forEach { (value, label) ->
                                    FilterChip(
                                        selected = posterOptions.focus == value,
                                        onClick = { onPosterOptions(posterOptions.copy(focus = value)) },
                                        enabled = !busy,
                                        label = { Text(label) },
                                        modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                                            .testTag("poster-focus:$value")
                                    )
                                }
                        }
                        Text("Depth strength", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("subtle" to "Soft", "balanced" to "Medium", "strong" to "Strong")
                                .forEach { (value, label) ->
                                    FilterChip(
                                        selected = posterOptions.strength == value,
                                        onClick = { onPosterOptions(posterOptions.copy(strength = value)) },
                                        enabled = !busy,
                                        label = { Text(label) },
                                        modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                                            .testTag("poster-strength:$value")
                                    )
                                }
                        }
                        TextButton(onClick = { onPosterOptions(CallerPosterOptions()) }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth().testTag("poster-use-global-settings")) {
                            Text("Use global poster settings")
                        }
                        Text("Changes affect this contact only. Default follows Settings → Full-Screen Caller Posters.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)

                    }
                }
                OutlinedButton(onClick = onEdit, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("contact-details-edit")) {
                    Text("Edit contact")
                }
                FilledTonalButton(onClick = onAddNumber, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("contact-details-add-number")) {
                    Text("Add another number to this contact")
                }
                OutlinedButton(onClick = onMerge, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("contact-details-merge")) {
                    Text("Merge with another contact")
                }
                OutlinedButton(onClick = onDelete, enabled = !busy,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("contact-details-delete")) {
                    SIcon(Symbol.DELETE, Modifier.size(18.dp), color = if (busy) MaterialTheme.colorScheme.onSurface.copy(alpha = .38f) else MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text(if (shownNumbers.size > 1) "Delete entire contact (all ${shownNumbers.size} numbers)"
                        else "Delete contact")
                }
                if (busy) Row(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Updating contact…", style = MaterialTheme.typography.bodyMedium)
                }
                if (!errorMessage.isNullOrBlank()) Text(errorMessage, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().testTag("contact-details-error").semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
    }
}

@Composable
private fun ContactNumberActions(number: String, busy: Boolean, onCall: (String) -> Unit, onMessage: (String) -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val callButton: @Composable (Modifier) -> Unit = { modifier ->
            FilledTonalButton(onClick = { onCall(number) }, enabled = !busy,
                modifier = modifier.heightIn(min = 48.dp).testTag("contact-details-call:$number")) {
                SIcon(Symbol.PHONE, Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("Call", maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f))
            }
        }
        val messageButton: @Composable (Modifier) -> Unit = { modifier ->
            OutlinedButton(onClick = { onMessage(number) }, enabled = !busy,
                modifier = modifier.heightIn(min = 48.dp).testTag("contact-details-message:$number")) {
                SIcon(Symbol.MESSAGE, Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("Message", maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).testTag("contact-details-message-label:$number"))
            }
        }
        if (fontScale >= 1.3f || maxWidth < 280.dp) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                callButton(Modifier.fillMaxWidth())
                messageButton(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                callButton(Modifier.weight(1f))
                messageButton(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ContactDetailsSystemBars() {
    val view = LocalView.current
    val lightBackground = MaterialTheme.colorScheme.background.luminance() > .5f
    DisposableEffect(view, lightBackground) {
        // Material 3 1.3 uses the system theme for its dialog icons. This app's
        // selected theme can differ; update only this sheet's own dialog window.
        val window = (view as? DialogWindowProvider)?.window
            ?: generateSequence(view.parent) { it.parent }
                .filterIsInstance<DialogWindowProvider>().firstOrNull()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val previousStatus = controller?.isAppearanceLightStatusBars
        val previousNavigation = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = lightBackground
        controller?.isAppearanceLightNavigationBars = lightBackground
        onDispose {
            if (previousStatus != null) controller?.isAppearanceLightStatusBars = previousStatus
            if (previousNavigation != null) controller?.isAppearanceLightNavigationBars = previousNavigation
        }
    }
}

/** Confirmation must never be mistaken for deletion of all numbers in this contact. */
@Composable
fun ContactNumberDeleteConfirmationDialog(
    request: ContactNumberDeleteRequest,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        modifier = Modifier.testTag("contact-number-delete-confirmation"),
        onDismissRequest = { if (!busy) onCancel() },
        properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
        icon = { SIcon(Symbol.DELETE, color = MaterialTheme.colorScheme.error) },
        title = { Text("Remove only this number?") },
        text = {
            Column(Modifier.heightIn(max = 330.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(request.contactName, style = MaterialTheme.typography.titleMedium)
                Text(request.number, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleLarge)
                Text("The contact and these other numbers will stay:")
                request.remainingNumbers.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                if (request.syncedAccount) Text("This change may sync to your other devices.")
                Text("This action does not delete the contact or its call history.")
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Removing only the selected number…")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !busy,
                modifier = Modifier.testTag("contact-number-delete-confirm")) { Text("Remove number") }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !busy,
                modifier = Modifier.testTag("contact-number-delete-cancel")) { Text("Keep number") }
        },
    )
}

/** Shows the activity's current deletion preview; confirmation itself changes no data. */
@Composable
fun ContactDeleteConfirmationDialog(
    name: String,
    numbers: List<String>,
    rawContactCount: Int,
    hasSyncedAccount: Boolean,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val shownNumbers = numbers.filter(String::isNotBlank).distinct()
    AlertDialog(
        modifier = Modifier.testTag("contact-delete-confirmation"),
        onDismissRequest = { if (!busy) onCancel() },
        properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
        icon = { SIcon(Symbol.DELETE, color = MaterialTheme.colorScheme.error) },
        title = { Text("Delete contact?") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(name.ifBlank { "Saved contact" }, style = MaterialTheme.typography.titleMedium)
                Text("This deletes the saved contact and all of its phone numbers.")
                shownNumbers.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (rawContactCount > 1) Text("All $rawContactCount linked contact entries are included.")
                if (hasSyncedAccount) Text("This deletion may also sync to your accounts and other devices.")
                Text("Your call history will stay.")
                if (busy) Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Deleting contact…")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !busy,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("contact-delete-confirm")) { Text("Delete contact") }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !busy,
                modifier = Modifier.testTag("contact-delete-cancel")) { Text("Cancel") }
        },
    )
}
