package com.scaller.premium

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.scaller.premium.data.AppPreferences
import com.scaller.premium.telecom.CallController
import com.scaller.premium.telecom.CallInfo
import com.scaller.premium.telecom.CallNotifications
import com.scaller.premium.telecom.CallStatus
import com.scaller.premium.telecom.CallUiState
import com.scaller.premium.telecom.AudioOutputType
import com.scaller.premium.telecom.primaryCall
import com.scaller.premium.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** Receives only our internal call notification intents; Telecom owns the real calls. */
class CallActivity : ComponentActivity() {
    private var preferredId by mutableStateOf<String?>(null)
    private var initialKeypad by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        consumeIntent(intent)
        setContent {
            val preferences = remember { AppPreferences(this) }
            var settings by remember { mutableStateOf(preferences.snapshot()) }
            DisposableEffect(preferences) {
                val subscription = preferences.observe { settings = preferences.snapshot() }
                onDispose { subscription.close() }
            }
            SCallerTheme(settings.appearance) { CallScreen(this, preferredId, initialKeypad, settings.keypadHand) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    override fun onPause() {
        CallController.state.value.calls.forEach { CallController.stopDtmf(it.id) }
        super.onPause()
    }

    private fun consumeIntent(intent: Intent?) {
        preferredId = intent?.getStringExtra(CallNotifications.EXTRA_CALL_ID)
        initialKeypad = intent?.getBooleanExtra("show_dialpad", false) == true
        if (intent?.action == CallNotifications.ACTION_ANSWER) {
            preferredId?.let(CallController::answer)
            // Do not replay an Answer action after an activity recreation.
            intent.action = null
        }
        // Have the wake attribute ready before Activity resume, not only after Compose draws.
        setIncomingScreenOn(CallController.state.value.calls.any { it.state == CallStatus.RINGING })
    }

    fun setIncomingScreenOn(incoming: Boolean) {
        if (Build.VERSION.SDK_INT >= 27) setTurnScreenOn(incoming)
        else {
            @Suppress("DEPRECATION")
            if (incoming) window.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CallScreen(activity: CallActivity, requestedId: String?, initialKeypad: Boolean, keypadHand: String) {
    val state by CallController.state.collectAsStateWithLifecycle()
    var preferredId by rememberSaveable { mutableStateOf(requestedId) }
    val primary = state.calls.primaryCall(preferredId)
    var keypad by rememberSaveable { mutableStateOf(initialKeypad) }
    var choosingAudio by rememberSaveable { mutableStateOf(false) }
    var managingParticipants by rememberSaveable { mutableStateOf(false) }
    var mergeSourceId by rememberSaveable { mutableStateOf<String?>(null) }
    var mergeTargetIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var endCurrentId by rememberSaveable { mutableStateOf<String?>(null) }
    var hadCall by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    SideEffect { WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
        isAppearanceLightStatusBars = colors.background.red > .5f
        isAppearanceLightNavigationBars = colors.background.red > .5f
    } }
    LaunchedEffect(requestedId) { preferredId = requestedId }
    LaunchedEffect(initialKeypad) { if (initialKeypad) keypad = true }
    LaunchedEffect(state.calls.isEmpty()) {
        if (state.calls.isNotEmpty()) hadCall = true
        else {
            // A recreated process may be rebinding to Telecom; give its call callbacks time to arrive.
            delay(if (hadCall) 300 else 2500)
            if (CallController.state.value.calls.isEmpty()) activity.finish()
        }
    }
    LaunchedEffect(primary?.state) { activity.setIncomingScreenOn(primary?.state == CallStatus.RINGING) }
    LaunchedEffect(primary?.id, primary?.state) {
        if (primary == null || primary.state in setOf(CallStatus.RINGING, CallStatus.DISCONNECTING, CallStatus.DISCONNECTED)) choosingAudio = false
        if (primary?.isConference != true) managingParticipants = false
    }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); CallController.clearMessage() }
    }
    DisposableEffect(primary?.id) { onDispose { primary?.id?.let(CallController::stopDtmf) } }

    Scaffold(
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (primary != null && primary.state == CallStatus.RINGING) {
                // Incoming decisions stay reachable while long caller names,
                // large fonts and other-call information scroll independently.
                Surface(color = colors.background) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        val current = state.calls.firstOrNull { it.id != primary.id && it.state == CallStatus.ACTIVE }
                        IncomingCallActions(primary, state.operationInProgress, current != null,
                            onAnswer = { preferredId = primary.id; CallController.answer(primary.id) },
                            onDecline = { CallController.reject(primary.id) }, showExplanation = false)
                        if (current != null && !primary.canAnswer) {
                            TextButton(onClick = { endCurrentId = current.id }, modifier = Modifier.padding(top = 4.dp)) {
                                Text("End current call", color = colors.error)
                            }
                        }
                    }
                }
            }
        },
    ) { insets ->
        if (primary == null) {
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(); Spacer(Modifier.height(18.dp)); Text(if (hadCall) "Call ended" else "Opening call controls…", color = colors.onSurfaceVariant) }
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("S CALLER", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
                    if (!primary.accountLabel.isNullOrBlank()) Surface(color = colors.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { SIcon(Symbol.SIM, Modifier.size(15.dp), colors.onSurfaceVariant); Spacer(Modifier.width(6.dp)); Text(primary.accountLabel.orEmpty(), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant) }
                    }
                }
                val compact = state.calls.size > 1 || primary.isConference
                Spacer(Modifier.height(if (compact) 18.dp else 30.dp))
                StatusBadge(primary)
                if (state.operationInProgress) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(Modifier.width(120.dp))
                    Text("Updating call controls…", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(if (compact) 16.dp else 24.dp))
                CallerPortrait(primary, compact)
                Spacer(Modifier.height(if (compact) 16.dp else 24.dp))
                Text(primary.displayName.ifBlank { primary.number.ifBlank { "Unknown caller" } }, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 34.sp, lineHeight = 41.sp), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (primary.number.isNotBlank() && primary.number != primary.displayName) {
                    Spacer(Modifier.height(8.dp)); Text(primary.number, style = MaterialTheme.typography.titleLarge, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(12.dp))
                Text(callDescription(primary), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                if (primary.state == CallStatus.RINGING && (primary.answerRequiresHold || !primary.canAnswer)) {
                    Text(if (primary.canAnswer) "Your current call will stay on hold."
                        else primary.answerUnavailableReason ?: "Answer is temporarily unavailable. Check your other call.",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
                }
                if (primary.isConference && primary.participants.isNotEmpty()) {
                    Text("${primary.participants.size} participants", style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
                if (state.calls.size > 1) {
                    Spacer(Modifier.height(22.dp))
                    state.calls.filter { it.id != primary.id && it.state != CallStatus.DISCONNECTED }.forEach { other ->
                        OtherCallCard(other, selectable = primary.state != CallStatus.RINGING && !state.operationInProgress) { preferredId = other.id }
                    }
                }
                Spacer(Modifier.height(32.dp))
                if (primary.state != CallStatus.RINGING) {
                    val controlsEnabled = primary.state !in setOf(CallStatus.DISCONNECTED, CallStatus.DISCONNECTING)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        ToggleControl("Mute", Symbol.MIC, state.muted, controlsEnabled) { CallController.setMuted(!state.muted) }
                        ToggleControl("Keypad", Symbol.KEYPAD, keypad, primary.state == CallStatus.ACTIVE) { keypad = true }
                        val selectedOutput = state.availableAudioOutputs.firstOrNull { it.id == state.selectedAudioOutputId }
                        ToggleControl("Audio", Symbol.VOLUME, selectedOutput != null && selectedOutput.type != AudioOutputType.EARPIECE,
                            controlsEnabled && state.availableAudioOutputs.isNotEmpty()) { choosingAudio = true }
                    }
                    state.availableAudioOutputs.firstOrNull { it.id == state.selectedAudioOutputId }?.let { output ->
                        Text(output.label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(12.dp))
                    MultiCallControls(
                        primary, state,
                        onHold = { CallController.setHeld(primary.id, primary.state != CallStatus.HOLDING) },
                        onSwap = { activeId, heldId -> preferredId = heldId; CallController.swapCalls(activeId, heldId) },
                        onMerge = { targets ->
                            if (targets.size == 1) CallController.mergeCalls(primary.id, targets.single())
                            else { mergeSourceId = primary.id; mergeTargetIds = targets }
                        },
                        onMergeConference = { CallController.mergeConference(primary.id) },
                        onSwapConference = { CallController.swapConference(primary.id) },
                        onAddCall = {
                            val live = CallController.state.value
                            if (live.canAddCall && !live.operationInProgress && live.calls.none { it.state == CallStatus.RINGING }) {
                                runCatching {
                                    activity.startActivity(Intent(activity, MainActivity::class.java).apply {
                                        action = Intent.ACTION_DIAL
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                                    })
                                }.onFailure { uiScope.launch { snackbar.showSnackbar("Could not open the keypad. Please reopen S Caller.") } }
                            }
                        },
                        onManageParticipants = { managingParticipants = true },
                    )
                    Spacer(Modifier.height(30.dp))
                    CallAction(if (primary.isConference) "End conference" else "End call", Symbol.END_CALL, DeclineRed, controlsEnabled) { CallController.disconnect(primary.id) }
                }
                Spacer(Modifier.height(28.dp))
                Text("Mobile network call", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (keypad && primary != null && primary.state == CallStatus.ACTIVE) {
        InCallKeypad(primary.id, keypadHand) { keypad = false; CallController.stopDtmf(primary.id) }
    }
    if (choosingAudio && primary != null && primary.state !in setOf(CallStatus.RINGING, CallStatus.DISCONNECTING, CallStatus.DISCONNECTED)) {
        AlertDialog(
            onDismissRequest = { choosingAudio = false },
            title = { Text("Call audio") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.availableAudioOutputs.isEmpty()) Text("No audio outputs are available yet. Please try again.")
                    state.availableAudioOutputs.forEach { output ->
                        val selected = output.id == state.selectedAudioOutputId
                        OutlinedButton(
                            onClick = { choosingAudio = false; CallController.selectAudioOutput(output.id) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(output.label, modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosingAudio = false }) { Text("Done") } },
        )
    }
    if (managingParticipants && primary?.isConference == true) {
        AlertDialog(
            onDismissRequest = { managingParticipants = false },
            title = { Text("Conference participants") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (primary.participants.isEmpty()) Text("Your network does not expose individual participants for this conference.")
                    primary.participants.forEach { person ->
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ContactAvatar(person.displayName, person.photoUri, 38.dp)
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text(person.displayName.ifBlank { person.number.ifBlank { "Participant" } }, style = MaterialTheme.typography.titleSmall)
                                    if (person.number.isNotBlank() && person.number != person.displayName) Text(person.number, style = MaterialTheme.typography.bodySmall)
                                    if (person.state == CallStatus.HOLDING) Text("On hold", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                if (person.canSeparate) TextButton(enabled = !state.operationInProgress,
                                    onClick = { CallController.separateParticipant(primary.id, person.id) }) { Text("Separate") }
                                if (person.canDisconnect) TextButton(enabled = !state.operationInProgress,
                                    onClick = { CallController.disconnectParticipant(primary.id, person.id) }) { Text("End", color = colors.error) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { managingParticipants = false }) { Text("Done") } },
        )
    }
    mergeSourceId?.let { sourceId ->
        AlertDialog(
            onDismissRequest = { mergeSourceId = null },
            title = { Text("Merge with a call") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val available = state.calls.firstOrNull { it.id == sourceId }?.conferenceableCallIds.orEmpty()
                    val targets = state.calls.filter { it.id in mergeTargetIds && it.id in available }
                    if (targets.isEmpty()) Text("No eligible call is available now.")
                    targets.forEach { target ->
                        OutlinedButton(enabled = !state.operationInProgress, onClick = {
                            mergeSourceId = null
                            CallController.mergeCalls(sourceId, target.id)
                        }, modifier = Modifier.fillMaxWidth()) { Text(target.displayName.ifBlank { target.number }) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { mergeSourceId = null }) { Text("Cancel") } },
        )
    }
    endCurrentId?.let { id ->
        val current = state.calls.firstOrNull { it.id == id }
        if (current != null) AlertDialog(
            onDismissRequest = { endCurrentId = null },
            title = { Text("End current call?") },
            text = { Text("This will disconnect ${current.displayName.ifBlank { "the current caller" }}. You can then answer the waiting call.") },
            confirmButton = { TextButton(onClick = { endCurrentId = null; CallController.disconnect(id) }) { Text("End current call", color = colors.error) } },
            dismissButton = { TextButton(onClick = { endCurrentId = null }) { Text("Cancel") } },
        )
    }
    if (primary?.requiresAccountSelection == true) {
        AlertDialog(
            onDismissRequest = { CallController.disconnect(primary.id) },
            title = { Text("Choose a calling SIM") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (primary.availableAccounts.isEmpty()) Text("No calling SIM is available. Check your SIM settings and try again.")
                    primary.availableAccounts.forEach { account ->
                        OutlinedButton(onClick = { CallController.selectPhoneAccount(primary.id, account.handle) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                            SIcon(Symbol.SIM, color = colors.primary); Spacer(Modifier.width(12.dp)); Text(account.label)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { CallController.disconnect(primary.id) }) { Text("Cancel call") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InCallKeypad(callId: String, keypadHand: String, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val owner = LocalLifecycleOwner.current
    val digits = remember(callId) { Channel<Char>(Channel.BUFFERED) }
    var entered by rememberSaveable(callId) { mutableStateOf("") }
    LaunchedEffect(callId, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                for (digit in digits) {
                    // Preserve every IVR digit even when the user types faster than the tone duration.
                    CallController.playDtmf(callId, digit)
                    try { delay(160) } finally { CallController.stopDtmf(callId) }
                    delay(60)
                }
            } finally {
                CallController.stopDtmf(callId)
                while (digits.tryReceive().isSuccess) { /* Never replay queued digits after pause. */ }
            }
        }
    }
    DisposableEffect(callId) { onDispose { digits.close(); CallController.stopDtmf(callId) } }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = colors.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("In-call keypad", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f)); IconButton(onClick = onClose) { SIcon(Symbol.CLOSE, description = "Close keypad") } }
            Text(entered.ifBlank { "Enter digits" }, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.headlineMedium, color = if (entered.isEmpty()) colors.onSurfaceVariant else colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            OneHandedKeypad(keypadHand) {
                listOf("123", "456", "789", "*0#").forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { digit -> OutlinedButton(onClick = {
                            if (digits.trySend(digit).isSuccess) entered = (entered + digit).takeLast(32)
                        }, modifier = Modifier.weight(1f).padding(vertical = 5.dp).height(58.dp),
                            contentPadding = PaddingValues(8.dp), shape = RoundedCornerShape(18.dp)) { Text(digit.toString(), fontSize = 26.sp) } }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StatusBadge(call: CallInfo) {
    val text = when (call.state) {
        CallStatus.RINGING -> "INCOMING CALL"
        CallStatus.DIALING, CallStatus.CONNECTING -> "CALLING"
        CallStatus.ACTIVE -> "CONNECTED"
        CallStatus.HOLDING -> "ON HOLD"
        CallStatus.DISCONNECTING, CallStatus.DISCONNECTED -> "ENDING CALL"
        CallStatus.OTHER -> "CALL IN PROGRESS"
    }
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(20.dp)) { Text(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer) }
}

@Composable
private fun CallerPortrait(call: CallInfo, compact: Boolean = false) {
    val animatedAlpha = if (call.state == CallStatus.RINGING) {
        val transition = rememberInfiniteTransition(label = "Incoming ring")
        transition.animateFloat(.15f, .6f, infiniteRepeatable(tween(1700), RepeatMode.Reverse), label = "Ring visibility").value
    } else .22f
    Box(Modifier.size(if (compact) 120.dp else 156.dp).border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = animatedAlpha), CircleShape).background(Brush.radialGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = .15f), Color.Transparent)), CircleShape), contentAlignment = Alignment.Center) {
        Box(Modifier.size(if (compact) 106.dp else 138.dp).border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .18f), CircleShape), contentAlignment = Alignment.Center) {
            if (call.isConference) SIcon(Symbol.GROUP, Modifier.size(62.dp), MaterialTheme.colorScheme.primary)
            else ContactAvatar(call.displayName, call.photoUri, if (compact) 92.dp else 120.dp)
        }
    }
}

@Composable
private fun callDescription(call: CallInfo): String {
    val now by produceState(System.currentTimeMillis(), call.id, call.state) { while (call.state == CallStatus.ACTIVE || call.state == CallStatus.HOLDING) { value = System.currentTimeMillis(); delay(1000) } }
    return when (call.state) {
        CallStatus.RINGING -> "Tap Answer to connect"
        CallStatus.DIALING -> "Dialing…"
        CallStatus.CONNECTING -> "Connecting…"
        CallStatus.ACTIVE, CallStatus.HOLDING -> {
            if (call.connectTimeMillis <= 0) if (call.state == CallStatus.HOLDING) "On hold" else "Connected"
            else {
                val seconds = ((now - call.connectTimeMillis).coerceAtLeast(0) / 1000)
                val duration = if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)
                if (call.state == CallStatus.HOLDING) "On hold · $duration" else duration
            }
        }
        CallStatus.DISCONNECTED -> "Call ended"
        CallStatus.DISCONNECTING -> "Ending…"
        CallStatus.OTHER -> "Waiting for your network"
    }
}

@Composable
private fun OtherCallCard(call: CallInfo, selectable: Boolean, onSelect: () -> Unit) {
    if (selectable) OutlinedButton(onClick = onSelect, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(14.dp)) {
        OtherCallContent(call, selectable = true)
    } else Surface(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) { OtherCallContent(call, selectable = false) }
    }
}

@Composable
private fun RowScope.OtherCallContent(call: CallInfo, selectable: Boolean) {
    SIcon(Symbol.PHONE, color = MaterialTheme.colorScheme.primary)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp), horizontalAlignment = Alignment.Start) {
        Text(call.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (call.state == CallStatus.HOLDING) if (selectable) "On hold · tap for controls" else "On hold" else if (call.state == CallStatus.ACTIVE) "Current call" else "Another call", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (selectable) SIcon(Symbol.CHEVRON, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun CallAction(label: String, symbol: Symbol, background: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(80.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = background, contentColor = Color.White)) { SIcon(symbol, Modifier.size(32.dp), Color.White, label) }
        Spacer(Modifier.height(12.dp)); Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ToggleControl(label: String, symbol: Symbol, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(min = 76.dp)) {
        FilledIconToggleButton(checked = selected, onCheckedChange = { onClick() }, enabled = enabled, modifier = Modifier.size(64.dp), colors = IconButtonDefaults.filledIconToggleButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, checkedContainerColor = MaterialTheme.colorScheme.primaryContainer)) {
            SIcon(symbol, Modifier.size(26.dp), if (enabled) if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f), label)
        }
        Spacer(Modifier.height(9.dp)); Text(label, style = MaterialTheme.typography.labelLarge, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
