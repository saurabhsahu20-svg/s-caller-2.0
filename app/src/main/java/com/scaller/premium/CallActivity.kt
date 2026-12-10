package com.scaller.premium

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.lifecycleScope
import com.scaller.premium.data.AppPreferences
import com.scaller.premium.data.CallerPosterStore
import com.scaller.premium.data.SpamReportStore
import com.scaller.premium.data.SmartSpamEngine
import com.scaller.premium.telecom.CallController
import com.scaller.premium.telecom.CallNotifications
import com.scaller.premium.telecom.CallStatus
import com.scaller.premium.telecom.CallScreenPresence
import com.scaller.premium.telecom.CallTouchProtection
import com.scaller.premium.telecom.CallTouchSequenceGate
import com.scaller.premium.telecom.primaryCall
import com.scaller.premium.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

/** Receives only our internal call notification intents; Telecom owns the real calls. */
class CallActivity : ComponentActivity() {
    private var preferredId by mutableStateOf<String?>(null)
    private var initialKeypad by mutableStateOf(false)
    private val touchSequence = CallTouchSequenceGate()
    private var observedNearEpoch = 0L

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
            SCallerTheme(settings.appearance) {
                CallScreen(this, preferredId, initialKeypad, settings.keypadHand,
                    settings.showNumberWithName, settings.callerNameSize,
                    settings.outgoingCallStyle, settings.callerPosterDepthEnabled,
                    settings.callerPosterFocus, settings.callerPosterStrength,
                    settings.spamAlertsEnabled, settings.showCallerIdentification,
                    settings.cartoonFallbackEnabled)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                CallTouchProtection.state.collect { syncNearEarTouchState() }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        CallScreenPresence.setVisible(this, true)
    }

    override fun onStop() {
        CallScreenPresence.setVisible(this, false)
        super.onStop()
    }

    override fun onDestroy() {
        CallScreenPresence.setVisible(this, false)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    override fun onPause() {
        cancelPressedControls()
        CallController.state.value.calls.forEach { CallController.stopDtmf(it.id) }
        super.onPause()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        syncNearEarTouchState()
        if (touchSequence.consume(
                down = event.actionMasked == MotionEvent.ACTION_DOWN,
                ended = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL,
                nearEar = CallTouchProtection.state.value.nearEar,
            )) return true
        return super.dispatchTouchEvent(event)
    }

    private fun syncNearEarTouchState() {
        val protection = CallTouchProtection.state.value
        if (protection.nearEpoch != observedNearEpoch) {
            observedNearEpoch = protection.nearEpoch
            cancelPressedControls()
        }
    }

    private fun cancelPressedControls() {
        touchSequence.interrupt()
        val time = SystemClock.uptimeMillis()
        val cancelled = MotionEvent.obtain(time, time, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        try { super.dispatchTouchEvent(cancelled) } finally { cancelled.recycle() }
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
private fun CallScreen(activity: CallActivity, requestedId: String?, initialKeypad: Boolean, keypadHand: String,
    showNumberWithName: Boolean, callerNameSize: String, outgoingCallStyle: String,
    posterDepthEnabled: Boolean, posterFocus: String, posterStrength: String,
    spamAlertsEnabled: Boolean, showCallerIdentification: Boolean,
    cartoonFallbackEnabled: Boolean) {
    val state by CallController.state.collectAsStateWithLifecycle()
    val protection by CallTouchProtection.state.collectAsStateWithLifecycle()
    var preferredId by rememberSaveable { mutableStateOf(requestedId) }
    val primary = state.calls.primaryCall(preferredId)
    var manuallyLocked by rememberSaveable(primary?.id) { mutableStateOf(false) }
    val lockAvailable = primary != null && !primary.requiresAccountSelection &&
        primary.state in setOf(CallStatus.ACTIVE, CallStatus.HOLDING, CallStatus.DIALING, CallStatus.CONNECTING) &&
        state.calls.none { it.state == CallStatus.RINGING }
    val blocked = protection.nearEar || (manuallyLocked && lockAvailable)
    fun controlsBlocked(): Boolean = CallTouchProtection.state.value.nearEar || (manuallyLocked && lockAvailable)
    // Per-number custom poster takes precedence; contact photo remains the fallback.
    // All decoding is still bounded and asynchronous in rememberCallPhoto.
    val posterStore = remember { CallerPosterStore(activity) }
    val customPoster = remember(primary?.id, primary?.number) {
        primary?.takeUnless { it.isConference }?.number?.let(posterStore::get)
    }
    val contactPosterOptions = remember(primary?.id, primary?.number) {
        posterStore.options(primary?.number.orEmpty())
    }
    val photo = rememberCallPhoto(primary?.id,
        primary?.takeUnless { it.isConference }?.let { customPoster ?: it.photoUri })
    val reportedStore = remember { SpamReportStore(activity) }
    val spamAssessment = remember(primary?.id, primary?.state, primary?.displayName,
        primary?.number, primary?.savedContactName, primary?.callerVerification, spamAlertsEnabled) {
        primary?.takeIf { it.state == CallStatus.RINGING && spamAlertsEnabled }?.let {
            SmartSpamEngine.assess(it.displayName, !it.savedContactName.isNullOrBlank(),
                it.callerVerification, reportedStore.label(it.number))
        }
    }
    val hasPhoto = primary != null && !primary.isConference && photo != null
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
        isAppearanceLightStatusBars = !blocked && !hasPhoto && colors.background.red > .5f
        isAppearanceLightNavigationBars = !blocked && !hasPhoto && colors.background.red > .5f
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
    LaunchedEffect(lockAvailable) { if (!lockAvailable) manuallyLocked = false }
    LaunchedEffect(protection.nearEpoch, manuallyLocked) {
        // Dialogs own separate windows. Remove them as well as guarding their callbacks.
        if (protection.nearEpoch > 0 || manuallyLocked) {
            keypad = false
            choosingAudio = false
            managingParticipants = false
            mergeSourceId = null
            endCurrentId = null
            state.calls.forEach { CallController.stopDtmf(it.id) }
        }
    }
    BackHandler(enabled = blocked) { /* Move away or hold Unlock before leaving this call UI. */ }

    CallTouchProtectedContent(protection.nearEar, manuallyLocked && lockAvailable, onUnlock = { manuallyLocked = false }) {
      CallPresentation(
        state = state,
        primary = primary,
        photo = photo,
        showNumberWithName = showNumberWithName,
        callerNameSize = callerNameSize,
        outgoingCallStyle = outgoingCallStyle,
        posterDepthEnabled = contactPosterOptions.depthEnabled ?: posterDepthEnabled,
        posterFocus = contactPosterOptions.focus ?: posterFocus,
        posterStrength = contactPosterOptions.strength ?: posterStrength,
        showCallerIdentification = showCallerIdentification,
        cartoonFallbackEnabled = cartoonFallbackEnabled,
        spamAssessment = spamAssessment,
        keypadOpen = keypad,
        hadCall = hadCall,
        snackbar = snackbar,
        actions = CallPresentationActions(
            onAnswer = { id -> preferredId = id; CallController.answer(id) },
            onDecline = CallController::reject,
            onEndCurrent = { endCurrentId = it },
            onSelectCall = { preferredId = it },
            onMute = CallController::setMuted,
            onKeypad = { keypad = true },
            onAudio = { choosingAudio = true },
            onHold = CallController::setHeld,
            onSwap = { activeId, heldId -> preferredId = heldId; CallController.swapCalls(activeId, heldId) },
            onMerge = { sourceId, targets ->
                if (targets.size == 1) CallController.mergeCalls(sourceId, targets.single())
                else { mergeSourceId = sourceId; mergeTargetIds = targets }
            },
            onMergeConference = CallController::mergeConference,
            onSwapConference = CallController::swapConference,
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
            onDisconnect = CallController::disconnect,
        ).withTouchProtection(::controlsBlocked),
        onTouchLock = if (lockAvailable) ({ if (!controlsBlocked()) manuallyLocked = true }) else null,
      )
    }

    if (!blocked && keypad && primary != null && primary.state == CallStatus.ACTIVE) {
        InCallKeypad(primary.id, keypadHand, inputAllowed = { !controlsBlocked() }) { keypad = false; CallController.stopDtmf(primary.id) }
    }
    if (!blocked && choosingAudio && primary != null && primary.state !in setOf(CallStatus.RINGING, CallStatus.DISCONNECTING, CallStatus.DISCONNECTED)) {
        AlertDialog(
            onDismissRequest = { choosingAudio = false },
            title = { Text("Call audio") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.availableAudioOutputs.isEmpty()) Text("No audio outputs are available yet. Please try again.")
                    state.availableAudioOutputs.forEach { output ->
                        val selected = output.id == state.selectedAudioOutputId
                        OutlinedButton(
                            onClick = { if (!controlsBlocked()) { choosingAudio = false; CallController.selectAudioOutput(output.id) } },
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
    if (!blocked && managingParticipants && primary?.isConference == true) {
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
                                    onClick = { if (!controlsBlocked()) CallController.separateParticipant(primary.id, person.id) }) { Text("Separate") }
                                if (person.canDisconnect) TextButton(enabled = !state.operationInProgress,
                                    onClick = { if (!controlsBlocked()) CallController.disconnectParticipant(primary.id, person.id) }) { Text("End", color = colors.error) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { managingParticipants = false }) { Text("Done") } },
        )
    }
    mergeSourceId?.takeUnless { blocked }?.let { sourceId ->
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
                            if (!controlsBlocked()) {
                                mergeSourceId = null
                                CallController.mergeCalls(sourceId, target.id)
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text(target.displayName.ifBlank { target.number }) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { mergeSourceId = null }) { Text("Cancel") } },
        )
    }
    endCurrentId?.takeUnless { blocked }?.let { id ->
        val current = state.calls.firstOrNull { it.id == id }
        if (current != null) AlertDialog(
            onDismissRequest = { endCurrentId = null },
            title = { Text("End current call?") },
            text = { Text("This will disconnect ${current.displayName.ifBlank { "the current caller" }}. You can then answer the waiting call.") },
            confirmButton = { TextButton(onClick = { if (!controlsBlocked()) { endCurrentId = null; CallController.disconnect(id) } }) { Text("End current call", color = colors.error) } },
            dismissButton = { TextButton(onClick = { endCurrentId = null }) { Text("Cancel") } },
        )
    }
    if (!blocked && primary?.requiresAccountSelection == true) {
        AlertDialog(
            onDismissRequest = { if (!controlsBlocked()) CallController.disconnect(primary.id) },
            title = { Text("Choose a calling SIM") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (primary.availableAccounts.isEmpty()) Text("No calling SIM is available. Check your SIM settings and try again.")
                    primary.availableAccounts.forEach { account ->
                        OutlinedButton(onClick = { if (!controlsBlocked()) CallController.selectPhoneAccount(primary.id, account.handle) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                            SIcon(Symbol.SIM, color = colors.primary); Spacer(Modifier.width(12.dp)); Text(account.label)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { if (!controlsBlocked()) CallController.disconnect(primary.id) }) { Text("Cancel call") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InCallKeypad(callId: String, keypadHand: String, inputAllowed: () -> Boolean, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val owner = LocalLifecycleOwner.current
    val digits = remember(callId) { Channel<Char>(Channel.BUFFERED) }
    var entered by rememberSaveable(callId) { mutableStateOf("") }
    LaunchedEffect(callId, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                for (digit in digits) {
                    if (!inputAllowed()) continue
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
                            if (inputAllowed() && digits.trySend(digit).isSuccess) entered = (entered + digit).takeLast(32)
                        }, modifier = Modifier.weight(1f).padding(vertical = 5.dp).height(58.dp),
                            contentPadding = PaddingValues(8.dp), shape = RoundedCornerShape(18.dp)) { Text(digit.toString(), fontSize = 26.sp) } }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
