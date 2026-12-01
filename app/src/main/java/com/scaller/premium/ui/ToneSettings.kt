package com.scaller.premium.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.scaller.premium.audio.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Screen owner keeps previews foreground-only and never applies a tone on permission return. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToneSettingsSheet(callInProgress: Boolean, onDismiss: () -> Unit, onMessageAppSettings: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable { mutableStateOf(ToneKind.RINGTONE) }
    var allowed by remember { mutableStateOf(ToneDefaults.canWrite(context)) }
    var selected by remember { mutableStateOf<Map<ToneKind, String?>>(emptyMap()) }
    var preview by remember { mutableStateOf(TonePreviewState()) }
    var applying by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeIsError by remember { mutableStateOf(false) }
    var importGeneration by remember { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var bundledReady by remember { mutableStateOf(false) }
    var readyToneIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Asset extraction and disk metadata must never block Compose's first frame.
    LaunchedEffect(context, importGeneration) {
        val (bundled, ready) = withContext(Dispatchers.IO) {
            val hasAssets = ToneFiles.bundledAvailable(context)
            val ids = ToneCatalog.importedRingtones.filter { ToneFiles.imported(context, it) != null }
                .map { it.id }.toSet()
            (hasAssets && ids.size == ToneCatalog.importedRingtones.size) to ids
        }
        bundledReady = bundled
        readyToneIds = ready
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { chosen ->
        if (chosen.isNotEmpty()) {
            importing = true
            scope.launch {
                try {
                    val result = ToneImporter.import(context, chosen)
                    importGeneration++
                    notice = "Imported ${result.imported} of 10 ringtones." +
                        if (result.errors.isNotEmpty()) " Some files were skipped: ${result.errors.first()}" else ""
                    noticeIsError = result.errors.isNotEmpty()
                } finally { importing = false }
            }
        }
    }
    val controller = remember(context) { TonePreviewController(context) { preview = it } }
    val hasCall by rememberUpdatedState(callInProgress)
    fun refresh() {
        scope.launch {
            val state = withContext(Dispatchers.IO) {
                ToneDefaults.canWrite(context) to ToneKind.entries.associateWith { ToneDefaults.currentId(context, it) }
            }
            allowed = state.first
            selected = state.second
        }
    }
    DisposableEffect(lifecycle, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) controller.setPlaybackAllowed(false)
            if (event == Lifecycle.Event.ON_RESUME) {
                controller.setPlaybackAllowed(!hasCall)
                refresh()
            }
        }
        lifecycle.addObserver(observer)
        controller.setPlaybackAllowed(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !hasCall)
        refresh()
        onDispose { lifecycle.removeObserver(observer); controller.setPlaybackAllowed(false) }
    }
    LaunchedEffect(callInProgress) {
        controller.setPlaybackAllowed(!callInProgress && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    val busy by rememberUpdatedState(applying)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true,
        confirmValueChange = { value -> value != SheetValue.Hidden || !busy })
    ModalBottomSheet(onDismissRequest = { if (!applying) onDismiss() }, sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        TonePickerContent(
            kind = kind, canWrite = allowed, selectedId = selected[kind], preview = preview,
            applying = applying || importing, callInProgress = callInProgress,
            importGeneration = importGeneration,
            bundledReady = bundledReady,
            readyToneIds = readyToneIds,
            onImport = { if (!importing && !applying && !callInProgress) importPicker.launch(arrayOf("audio/mpeg", "audio/mp3", "audio/*")) },
            notice = preview.error ?: notice, noticeIsError = preview.error != null || noticeIsError,
            onKind = { controller.stop(); kind = it; notice = null },
            onPreview = { tone ->
                if (preview.toneId == tone.id) controller.stop()
                else { notice = null; scope.launch(start = CoroutineStart.UNDISPATCHED) { controller.preview(tone) } }
            },
            onApply = { tone ->
                if (!applying && !callInProgress) {
                    controller.stop()
                    applying = true
                    notice = null
                    scope.launch {
                        try {
                            val result = ToneDefaults.apply(context, tone)
                            notice = result.message
                            noticeIsError = result.status != ToneApplyStatus.APPLIED
                            refresh()
                        } finally { applying = false }
                    }
                }
            },
            onAllow = {
                controller.stop()
                ToneDefaults.openWriteSettings(context).onFailure { notice = it.message; noticeIsError = true }
            },
            onMessageAppSettings = { controller.stop(); onMessageAppSettings() },
            onSoundSettings = {
                controller.stop()
                ToneDefaults.openSoundSettings(context).onFailure { notice = "Your phone's sound settings could not be opened."; noticeIsError = true }
            },
            onClose = { if (!applying) onDismiss() },
        )
    }
}

/** Pure content used by the live sheet and gesture/UI regression tests. */
@Composable
fun TonePickerContent(
    kind: ToneKind,
    canWrite: Boolean,
    selectedId: String?,
    preview: TonePreviewState,
    applying: Boolean,
    callInProgress: Boolean,
    notice: String?,
    noticeIsError: Boolean,
    onKind: (ToneKind) -> Unit,
    onPreview: (ToneSpec) -> Unit,
    onApply: (ToneSpec) -> Unit,
    onAllow: () -> Unit,
    onMessageAppSettings: () -> Unit,
    onSoundSettings: () -> Unit,
    onClose: () -> Unit,
    onImport: () -> Unit = {},
    importGeneration: Int = 0,
    bundledReady: Boolean = false,
    readyToneIds: Set<String> = emptySet(),
) {
    val context = LocalContext.current
    val scroll = remember(kind) { ScrollState(0) }
    Column(Modifier.fillMaxWidth().fillMaxHeight(.92f).testTag("tone-picker")) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Sounds for your day", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose, enabled = !applying, modifier = Modifier.testTag("tone-picker-close")) {
                SIcon(Symbol.CLOSE, description = "Close sounds")
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ToneKind.entries.forEach { option ->
                FilterChip(selected = option == kind, onClick = { onKind(option) }, enabled = !applying,
                    label = { Text(if (option == ToneKind.RINGTONE) "Ringtones · 10" else "Message tones · 5") },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("tone-kind-${option.name}"))
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
            .padding(horizontal = 22.dp).padding(top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(if (kind == ToneKind.RINGTONE) {
                if (bundledReady) "Ten professional 30-second tunes are built into S Caller. Preview and set one — no import needed."
                else "Ten 30-second tones. This build does not contain bundled MP3s, so import the tone pack."
            } else "Five short message tones. Sets your phone's default notification sound; your messaging app may use a separate sound.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (kind == ToneKind.RINGTONE && !bundledReady) {
                FilledTonalButton(onClick = onImport, enabled = !applying && !callInProgress,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("tone-import-mp3")) {
                    Text("Import 10 MP3 ringtones")
                }
                Text("Extract the ringtone ZIP, then select all ten MP3 files. Music stays on this phone; the older five ringtone choices have been replaced.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (kind == ToneKind.NOTIFICATION) OutlinedButton(onClick = onMessageAppSettings, enabled = !applying,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("tone-message-settings")) {
                Text("Messaging app sound settings")
            }
            if (!canWrite) Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Allow sound changes", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("Allow S Caller to modify system settings to set a default tone. You can preview without this access.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    FilledTonalButton(onClick = onAllow, enabled = !applying,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("tone-allow-settings")) { Text("Allow sound changes") }
                    Text("After returning, tap Set on your chosen tone.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            if (callInProgress) Text("Finish your call to preview or change a tone.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("tone-call-active"))
            if (applying) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Applying sound…", style = MaterialTheme.typography.bodyMedium)
            }
            notice?.let {
                Text(it, color = if (noticeIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().testTag("tone-notice").semantics { liveRegion = LiveRegionMode.Polite })
            }
            ToneCatalog.forKind(kind).forEach { tone ->
                val importedReady = !ToneCatalog.isImported(tone) || tone.id in readyToneIds
                ToneChoiceCard(tone, tone.id == selectedId, preview,
                    previewEnabled = importedReady && !applying && !callInProgress,
                    applyEnabled = importedReady && canWrite && !applying && !callInProgress && tone.id != selectedId,
                    onPreview = { onPreview(tone) }, onApply = { onApply(tone) })
            }
            Text("Preview uses media volume. Incoming calls follow your phone's ringtone volume, silent mode and Do Not Disturb.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onSoundSettings, enabled = !applying,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("tone-system-settings")) { Text("Phone sound settings") }
        }
    }
}

@Composable
private fun ToneChoiceCard(tone: ToneSpec, selected: Boolean, preview: TonePreviewState,
    previewEnabled: Boolean, applyEnabled: Boolean, onPreview: () -> Unit, onApply: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val previewing = preview.toneId == tone.id
    Surface(color = if (selected) colors.primaryContainer else colors.surface, shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth().testTag("tone-card-${tone.id}")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SIcon(if (tone.kind == ToneKind.RINGTONE) Symbol.BELL else Symbol.MESSAGE, color = colors.primary)
                Column(Modifier.weight(1f)) {
                    Text(tone.title, style = MaterialTheme.typography.titleMedium)
                    Text(if (selected) "Current sound" else "${tone.durationMillis / 1000.0}s", style = MaterialTheme.typography.labelMedium,
                        color = colors.primary, modifier = Modifier.testTag("tone-status-${tone.id}"))
                }
                if (selected) SIcon(Symbol.CHECK, color = colors.primary, description = "Current sound")
            }
            Text(tone.description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            val largeText = LocalDensity.current.fontScale >= 1.3f
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val previewButton: @Composable (Modifier) -> Unit = { modifier ->
                    OutlinedButton(onClick = onPreview, enabled = previewEnabled,
                        modifier = modifier.heightIn(min = 48.dp).testTag("tone-preview-${tone.id}")) {
                        Text(if (previewing && preview.preparing) "Preparing…" else if (previewing) "Stop preview" else "Preview")
                    }
                }
                val setButton: @Composable (Modifier) -> Unit = { modifier ->
                    FilledTonalButton(onClick = onApply, enabled = applyEnabled,
                        modifier = modifier.heightIn(min = 48.dp).testTag("tone-apply-${tone.id}")) {
                        Text(if (selected) "Selected" else if (tone.kind == ToneKind.RINGTONE) "Set ringtone" else "Set notification")
                    }
                }
                if (largeText || maxWidth < 310.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        previewButton(Modifier.fillMaxWidth()); setButton(Modifier.fillMaxWidth())
                    }
                } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    previewButton(Modifier.weight(1f)); setButton(Modifier.weight(1f))
                }
            }
        }
    }
}
