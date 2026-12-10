package com.scaller.premium.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scaller.premium.telecom.AudioOutputType
import com.scaller.premium.telecom.CallInfo
import com.scaller.premium.telecom.CallStatus
import com.scaller.premium.telecom.CallerVerification
import com.scaller.premium.telecom.CallUiState
import com.scaller.premium.data.SpamAssessment
import com.scaller.premium.data.WarningStrength
import kotlinx.coroutines.delay

/** Explicit UI actions: the activity/controller still own and revalidate every call operation. */
internal data class CallPresentationActions(
    val onAnswer: (String) -> Unit,
    val onDecline: (String) -> Unit,
    val onEndCurrent: (String) -> Unit,
    val onSelectCall: (String) -> Unit,
    val onMute: (Boolean) -> Unit,
    val onKeypad: () -> Unit,
    val onAudio: () -> Unit,
    val onHold: (String, Boolean) -> Unit,
    val onSwap: (String, String) -> Unit,
    val onMerge: (String, List<String>) -> Unit,
    val onMergeConference: (String) -> Unit,
    val onSwapConference: (String) -> Unit,
    val onAddCall: () -> Unit,
    val onManageParticipants: () -> Unit,
    val onDisconnect: (String) -> Unit,
)

/** White text and dark control surfaces remain legible over a bright photo, in every app theme. */
private fun photoColors(base: ColorScheme): ColorScheme = base.copy(
    primary = Color(0xFF76F3C6), onPrimary = Color(0xFF003324),
    primaryContainer = Color(0xFF113E30), onPrimaryContainer = Color(0xFFE4FFF4),
    background = Color.Black, onBackground = Color.White,
    surface = Color(0xFF08130F), onSurface = Color.White,
    surfaceVariant = Color(0xFF172E25), onSurfaceVariant = Color(0xFFE0EBE5),
    outline = Color(0xFF90A69B), outlineVariant = Color(0xFF3B5348),
    error = Color(0xFFFF9EAC), onError = Color(0xFF4A0715),
)

/** Deep-blue glass colors for outgoing/connected calls, separate from incoming styling. */
private fun blueGlassColors(base: ColorScheme): ColorScheme = base.copy(
    primary = Color(0xFFB7D6FF), onPrimary = Color(0xFF072B50),
    primaryContainer = Color(0xFF164F79), onPrimaryContainer = Color.White,
    background = Color(0xFF092E4C), onBackground = Color.White,
    surface = Color(0xFF123B5A), onSurface = Color.White,
    surfaceVariant = Color(0xFF376788), onSurfaceVariant = Color(0xFFE4F1FF),
    outline = Color(0xFF9FBFDA), outlineVariant = Color(0xFF467392),
)

/**
 * Shared production presentation, also rendered directly by instrumentation with synthetic images.
 * A missing/loading photo never gates controls. Conference calls deliberately use the group fallback.
 */
@Composable
internal fun CallPresentation(
    state: CallUiState,
    primary: CallInfo?,
    photo: ImageBitmap?,
    keypadOpen: Boolean,
    hadCall: Boolean,
    snackbar: SnackbarHostState,
    actions: CallPresentationActions,
    modifier: Modifier = Modifier,
    onTouchLock: (() -> Unit)? = null,
    showNumberWithName: Boolean = true,
    callerNameSize: String = "default",
    outgoingCallStyle: String = "photo",
    posterDepthEnabled: Boolean = false,
    posterFocus: String = "top",
    posterStrength: String = "balanced",
    showCallerIdentification: Boolean = true,
    cartoonFallbackEnabled: Boolean = true,
    spamAssessment: SpamAssessment? = null,
) {
    // Incoming-call presentation is independent of the selected outgoing style.
    val cartoonFallback = primary != null && !primary.isConference && photo == null && cartoonFallbackEnabled
    val namedIncomingPoster = cartoonFallback && primary?.state == CallStatus.RINGING &&
        callerPortraitStyle(callerGivenName(primary)) != CallerPortraitStyle.CLASSIC
    val blueGlass = primary != null && !cartoonFallback &&
        primary.state != CallStatus.RINGING && outgoingCallStyle == "glass"
    val hasPhoto = primary != null && !primary.isConference && photo != null && !blueGlass
    val immersive = hasPhoto || blueGlass || cartoonFallback
    val gradientFallback = primary?.state == CallStatus.RINGING && !hasPhoto && !cartoonFallback
    val outerColors = MaterialTheme.colorScheme
    MaterialTheme(colorScheme = when {
        blueGlass -> blueGlassColors(outerColors)
        hasPhoto || gradientFallback || cartoonFallback -> photoColors(outerColors)
        else -> outerColors
    }) {
        val colors = MaterialTheme.colorScheme
        Box(modifier.fillMaxSize().background(colors.background).testTag("call-scene")) {
            if (blueGlass) {
                Box(Modifier.matchParentSize().background(Brush.linearGradient(
                    listOf(Color(0xFF123B7A), Color(0xFF346F87), Color(0xFF0B4664), Color(0xFF032F55))
                )).testTag("outgoing-blue-glass-background"))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = .15f),
                    .42f to Color.Transparent,
                    1f to Color.Black.copy(alpha = .25f),
                )))
            }
            if (gradientFallback) {
                // A distinctive, original violet-blue fallback when a saved photo is unavailable.
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    listOf(Color(0xFF8B82F0), Color(0xFF5E5AE9), Color(0xFFB7A2EA), Color(0xFFD4BDE5))
                )).testTag("incoming-violet-gradient"))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Color(0xFF201A52).copy(alpha = .36f),
                    .28f to Color.Transparent,
                    .68f to Color.Transparent,
                    1f to Color(0xFF111136).copy(alpha = .54f),
                )))
            }
            if (cartoonFallback && primary != null) {
                // A photo-free contact or unknown caller gets one reusable 3D mascot;
                // the shirt initial is rendered on the portrait, never over real photos.
                CartoonCallerPoster(primary, Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = .59f),
                    .23f to Color.Black.copy(alpha = .25f),
                    .48f to Color.Transparent,
                    .80f to Color.Transparent,
                    1f to Color.Black.copy(alpha = .61f),
                )))
            }
            if (hasPhoto) {
                DepthCallerPoster(
                    photo = photo!!,
                    enabled = posterDepthEnabled,
                    focus = posterFocus,
                    strength = posterStrength,
                    modifier = Modifier.matchParentSize(),
                )
                // The photograph fills the whole window, including behind system bars and controls.
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = .67f),
                    .14f to Color.Black.copy(alpha = .34f),
                    .32f to Color.Black.copy(alpha = .02f),
                    .60f to Color.Black.copy(alpha = .08f),
                    .82f to Color.Black.copy(alpha = .48f),
                    1f to Color.Black.copy(alpha = .79f),
                )))
            }
            Scaffold(
                containerColor = Color.Transparent,
                contentColor = colors.onSurface,
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    if (primary != null && primary.state == CallStatus.RINGING) {
                        // Incoming decisions remain pinned while caller details scroll independently.
                        Surface(color = if (hasPhoto || cartoonFallback) Color.Transparent else colors.background) {
                            Column(
                                Modifier.fillMaxWidth().navigationBarsPadding()
                                    .padding(horizontal = 24.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val current = state.calls.firstOrNull { it.id != primary.id && it.state == CallStatus.ACTIVE }
                                IncomingCallActions(primary, state.operationInProgress, current != null,
                                    onAnswer = { actions.onAnswer(primary.id) },
                                    onDecline = { actions.onDecline(primary.id) }, showExplanation = false)
                                if (current != null && !primary.canAnswer) {
                                    TextButton(onClick = { actions.onEndCurrent(current.id) }, modifier = Modifier.padding(top = 4.dp)) {
                                        Text("End current call", color = colors.error)
                                    }
                                }
                            }
                        }
                    } else if (primary != null) {
                        // Always pin essential quick actions immediately above the red hang-up,
                        // so they never obscure the caller's face or require scrolling to reach.
                        val controlsEnabled = primary.state !in setOf(CallStatus.DISCONNECTED, CallStatus.DISCONNECTING)
                        val selectedOutput = state.availableAudioOutputs.firstOrNull { it.id == state.selectedAudioOutputId }
                        Surface(color = if (immersive) colors.surface.copy(alpha = .24f) else colors.background) {
                            Column(
                                Modifier.fillMaxWidth().navigationBarsPadding()
                                    .padding(horizontal = 18.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Row(Modifier.fillMaxWidth().testTag("call-quick-actions-near-end"),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically) {
                                    ToggleControl("Mute", Symbol.MIC, state.muted, controlsEnabled,
                                        compact = true) { actions.onMute(!state.muted) }
                                    ToggleControl("Keypad", Symbol.KEYPAD, keypadOpen,
                                        primary.state == CallStatus.ACTIVE, compact = true, onClick = actions.onKeypad)
                                    ToggleControl("Audio", Symbol.VOLUME,
                                        selectedOutput != null && selectedOutput.type != AudioOutputType.EARPIECE,
                                        controlsEnabled && state.availableAudioOutputs.isNotEmpty(),
                                        compact = true, onClick = actions.onAudio)
                                }
                                Spacer(Modifier.height(8.dp))
                                CallAction(if (primary.isConference) "End conference" else "End call",
                                    Symbol.END_CALL, DeclineRed, controlsEnabled) {
                                    actions.onDisconnect(primary.id)
                                }
                            }
                        }
                    }
                },
            ) { insets ->
                if (primary == null) {
                    Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(18.dp))
                            Text(if (hadCall) "Call ended" else "Opening call controls…", color = colors.onSurfaceVariant)
                        }
                    }
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize().padding(insets)) {
                        val compact = state.calls.size > 1 || primary.isConference
                        val compactWindow = maxHeight < 520.dp || maxWidth < 340.dp || LocalDensity.current.fontScale > 1.35f
                        val photoSpace = when {
                            compact || compactWindow -> 40.dp
                            primary.state == CallStatus.RINGING -> (maxHeight * .34f).coerceIn(112.dp, 260.dp)
                            primary.state == CallStatus.DIALING || primary.state == CallStatus.CONNECTING ->
                                (maxHeight * if (immersive) .39f else .24f).coerceIn(104.dp, 350.dp)
                            else -> (maxHeight * if (immersive) .30f else .20f).coerceIn(80.dp, 260.dp)
                        }
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                                .padding(horizontal = if (compactWindow) 20.dp else 28.dp, vertical = if (namedIncomingPoster) 8.dp else 20.dp)
                                .testTag("call-details-scroll"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (namedIncomingPoster) {
                                Text("S Caller", style = MaterialTheme.typography.titleMedium, color = Color.White)
                                Spacer(Modifier.height(4.dp))
                                Text("Incoming call", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                            } else {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("S CALLER", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                                        modifier = Modifier.weight(1f))
                                    if (onTouchLock != null && primary.state != CallStatus.RINGING) {
                                        IconButton(onClick = onTouchLock, modifier = Modifier.testTag("call-touch-lock")) {
                                            SIcon(Symbol.LOCK, description = "Lock call controls")
                                        }
                                    }
                                    if (!primary.accountLabel.isNullOrBlank()) {
                                        Surface(color = colors.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
                                            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                SIcon(Symbol.SIM, Modifier.size(15.dp), colors.onSurfaceVariant)
                                                Spacer(Modifier.width(6.dp))
                                                Text(primary.accountLabel.orEmpty(), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(if (compact || compactWindow) 18.dp else 30.dp))
                                StatusBadge(primary)
                            }
                            if (primary.state == CallStatus.RINGING && spamAssessment?.showWarning == true) {
                                Spacer(Modifier.height(10.dp))
                                SpamWarningCard(spamAssessment)
                            }
                            if (state.operationInProgress) {
                                Spacer(Modifier.height(12.dp))
                                LinearProgressIndicator(Modifier.width(120.dp))
                                Text("Updating call controls…", style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                            }
                            if (immersive) {
                                // Keep caller identity above the central portrait/gradient area.
                                Spacer(Modifier.height(12.dp))
                                CallerIdentity(primary, onPhoto = hasPhoto || cartoonFallback, compact = compactWindow, showNumberWithName = showNumberWithName, callerNameSize = callerNameSize, showCallerIdentification = showCallerIdentification, shadePanel = !namedIncomingPoster)
                                if (namedIncomingPoster && !primary.accountLabel.isNullOrBlank()) {
                                    Text(primary.accountLabel.orEmpty(), style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                                Spacer(Modifier.height(photoSpace))
                            } else {
                                Spacer(Modifier.height(if (compact) 16.dp else 24.dp))
                                CallerPortrait(primary, compact)
                                Spacer(Modifier.height(if (compact) 16.dp else 24.dp))
                                CallerIdentity(primary, onPhoto = false, compact = compactWindow, showNumberWithName = showNumberWithName, callerNameSize = callerNameSize, showCallerIdentification = showCallerIdentification)
                            }
                            if (primary.isConference && primary.participants.isNotEmpty()) {
                                Text("${primary.participants.size} participants", style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                            }
                            if (state.calls.size > 1) {
                                Spacer(Modifier.height(22.dp))
                                state.calls.filter { it.id != primary.id && it.state != CallStatus.DISCONNECTED }.forEach { other ->
                                    OtherCallCard(other, selectable = primary.state != CallStatus.RINGING && !state.operationInProgress) {
                                        actions.onSelectCall(other.id)
                                    }
                                }
                            }
                            Spacer(Modifier.height(if (immersive) 20.dp else 32.dp))
                            // MultiCallControls only renders for ACTIVE/HOLDING calls.
                            // Do not draw its rounded, semi-transparent parent while DIALING or CONNECTING:
                            // an otherwise empty 24dp-tall pill was covering the caller's nose.
                            if (primary.state == CallStatus.ACTIVE || primary.state == CallStatus.HOLDING) {
                                Column(
                                    Modifier.fillMaxWidth()
                                        .background(if (immersive) colors.surface.copy(alpha = if (blueGlass) .30f else .36f) else Color.Transparent, RoundedCornerShape(24.dp))
                                        .padding(horizontal = if (immersive) 8.dp else 0.dp, vertical = if (immersive) 12.dp else 0.dp)
                                        .testTag("call-controls-panel"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    MultiCallControls(primary, state,
                                        onHold = { actions.onHold(primary.id, primary.state != CallStatus.HOLDING) },
                                        onSwap = actions.onSwap,
                                        onMerge = { actions.onMerge(primary.id, it) },
                                        onMergeConference = { actions.onMergeConference(primary.id) },
                                        onSwapConference = { actions.onSwapConference(primary.id) },
                                        onAddCall = actions.onAddCall,
                                        onManageParticipants = actions.onManageParticipants)
                                }
                            }
                            Spacer(Modifier.height(28.dp))
                            if (!immersive) Surface(color = Color.Transparent, shape = RoundedCornerShape(20.dp)) {
                                Text("Mobile network call", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpamWarningCard(assessment: SpamAssessment) {
    val reported = assessment.strength == WarningStrength.REPORTED
    val tint = if (reported) Color(0xFFFFB7A0) else Color(0xFFFFD38E)
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("incoming-spam-warning"),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF2A1213).copy(alpha = .93f),
        border = androidx.compose.foundation.BorderStroke(1.dp, tint.copy(alpha = .7f)),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SIcon(Symbol.SHIELD, Modifier.size(25.dp), tint)
            Spacer(Modifier.width(9.dp))
            Column {
                Text(assessment.heading, style = MaterialTheme.typography.titleSmall, color = tint)
                Text(assessment.explanation,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFFE6D9),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Numbers (including unknown callers) are kept on exactly one visual line. */
internal fun shouldRenderCallerNumberSingleLine(label: String, rawNumber: String): Boolean {
    if (label.isBlank()) return false
    if (rawNumber.isNotBlank() && label == rawNumber) return true
    return label.count(Char::isDigit) >= 6 &&
        label.all { it.isDigit() || it.isWhitespace() || it in "+-()." }
}

@Composable
private fun CallerIdentity(call: CallInfo, onPhoto: Boolean, compact: Boolean, showNumberWithName: Boolean, callerNameSize: String, showCallerIdentification: Boolean, shadePanel: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth()
            // Soft text-only shading, maintaining legibility over even bright white photos.
            .background(if (onPhoto && shadePanel) Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = .70f), Color.Black.copy(alpha = .60f))
            ) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)), RoundedCornerShape(20.dp))
            .padding(horizontal = if (onPhoto) 8.dp else 0.dp, vertical = if (onPhoto) 8.dp else 0.dp)
            .testTag("call-identity-panel"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val identityLabel = call.displayName.ifBlank { call.number.ifBlank { "Unknown caller" } }
            .replace(10.toChar(), ' ').replace(13.toChar(), ' ')
        val preferredSize = when (callerNameSize) {
            "small" -> if (compact) 31.sp else 38.sp
            "large" -> if (compact) 46.sp else 62.sp
            else -> if (compact) 39.sp else 50.sp
        }
        val preferredLineHeight = when (callerNameSize) {
            "small" -> if (compact) 38.sp else 45.sp
            "large" -> if (compact) 54.sp else 70.sp
            else -> if (compact) 47.sp else 59.sp
        }
        val isNumberIdentity = shouldRenderCallerNumberSingleLine(identityLabel, call.number)
        if (isNumberIdentity) {
            // An unrecognised incoming/outgoing number can be 13+ characters.
            // The old fixed 50/62sp Text wrapped the final digit onto line two.
            // Use the proven auto-fit behavior of the dialpad for *all* call states.
            BasicText(
                text = identityLabel,
                modifier = Modifier.fillMaxWidth().testTag("call-caller-name"),
                style = MaterialTheme.typography.headlineLarge.copy(
                    color = colors.onSurface,
                    fontSize = preferredSize,
                    lineHeight = TextUnit.Unspecified,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                    textDirection = TextDirection.Ltr,
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 9.sp,
                    maxFontSize = preferredSize,
                    stepSize = 1.sp,
                ),
            )
        } else {
            Text(identityLabel,
                modifier = Modifier.fillMaxWidth().testTag("call-caller-name"),
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = preferredSize,
                    lineHeight = preferredLineHeight,
                ),
                color = colors.onSurface, textAlign = TextAlign.Center,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        // Saved contact identity and Telecom number verification are different
        // pieces of evidence. Display both without presenting either as a scam score.
        if (showCallerIdentification && call.state == CallStatus.RINGING && !call.isConference) {
            Spacer(Modifier.height(5.dp))
            Column(
                Modifier.fillMaxWidth().testTag("caller-identification-badge"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                callerIdentificationBadges(call).forEach { badge ->
                    Text(
                        badge.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            badge.warning -> Color(0xFFFF9BA9)
                            badge.positive -> Color(0xFF4DE3A2)
                            else -> colors.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (call.number.isNotBlank() && call.number != call.displayName &&
            (showNumberWithName || call.savedContactName.isNullOrBlank())) {
            Spacer(Modifier.height(8.dp))
            BasicText(
                text = call.number.replace(10.toChar(), ' ').replace(13.toChar(), ' '),
                modifier = Modifier.fillMaxWidth().testTag("call-caller-number"),
                style = MaterialTheme.typography.titleLarge.copy(
                    color = colors.onSurfaceVariant,
                    lineHeight = TextUnit.Unspecified,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Center,
                    textDirection = TextDirection.Ltr,
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 9.sp,
                    maxFontSize = 24.sp,
                    stepSize = 1.sp,
                ),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(callDescription(call), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center)
        if (call.state == CallStatus.RINGING && (call.answerRequiresHold || !call.canAnswer)) {
            Text(if (call.canAnswer) "Your current call will stay on hold."
                else call.answerUnavailableReason ?: "Answer is temporarily unavailable. Check your other call.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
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
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(20.dp)) {
        Text(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun CallerPortrait(call: CallInfo, compact: Boolean) {
    val animatedAlpha = if (call.state == CallStatus.RINGING) {
        val transition = rememberInfiniteTransition(label = "Incoming ring")
        transition.animateFloat(.15f, .6f, infiniteRepeatable(tween(1700), RepeatMode.Reverse), label = "Ring visibility").value
    } else .22f
    Box(Modifier.size(if (compact) 120.dp else 156.dp)
        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = animatedAlpha), CircleShape)
        .background(Brush.radialGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = .15f), Color.Transparent)), CircleShape)
        .testTag("call-fallback-portrait"), contentAlignment = Alignment.Center) {
        Box(Modifier.size(if (compact) 106.dp else 138.dp)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .18f), CircleShape), contentAlignment = Alignment.Center) {
            if (call.isConference) SIcon(Symbol.GROUP, Modifier.size(62.dp), MaterialTheme.colorScheme.primary)
            // The full-photo loader is the sole photo owner. Loading/failure uses initials, never an old thumbnail.
            else ContactAvatar(call.displayName, photoUri = null, size = if (compact) 92.dp else 120.dp)
        }
    }
}

@Composable
private fun callDescription(call: CallInfo): String {
    val now by produceState(System.currentTimeMillis(), call.id, call.state) {
        while (call.state == CallStatus.ACTIVE || call.state == CallStatus.HOLDING) {
            value = System.currentTimeMillis(); delay(1000)
        }
    }
    return when (call.state) {
        CallStatus.RINGING -> "Slide right to answer"
        CallStatus.DIALING -> "Dialing…"
        CallStatus.CONNECTING -> "Connecting…"
        CallStatus.ACTIVE, CallStatus.HOLDING -> {
            if (call.connectTimeMillis <= 0) if (call.state == CallStatus.HOLDING) "On hold" else "Connected"
            else {
                val seconds = (now - call.connectTimeMillis).coerceAtLeast(0) / 1000
                val duration = if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
                    else "%d:%02d".format(seconds / 60, seconds % 60)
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
    if (selectable) OutlinedButton(onClick = onSelect, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(14.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface)) {
        OtherCallContent(call, selectable = true)
    } else Surface(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) { OtherCallContent(call, selectable = false) }
    }
}

@Composable
private fun RowScope.OtherCallContent(call: CallInfo, selectable: Boolean) {
    SIcon(Symbol.PHONE, color = MaterialTheme.colorScheme.primary)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp), horizontalAlignment = Alignment.Start) {
        Text(call.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (call.state == CallStatus.HOLDING) if (selectable) "On hold · tap for controls" else "On hold"
            else if (call.state == CallStatus.ACTIVE) "Current call" else "Another call",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (selectable) SIcon(Symbol.CHEVRON, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun CallAction(label: String, symbol: Symbol, background: Color, enabled: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(80.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = background, contentColor = Color.White)) {
            SIcon(symbol, Modifier.size(32.dp), Color.White, label)
        }
        Spacer(Modifier.height(12.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ToggleControl(label: String, symbol: Symbol, selected: Boolean, enabled: Boolean, compact: Boolean = false, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(min = 76.dp)) {
        FilledIconToggleButton(checked = selected, onCheckedChange = { onClick() }, enabled = enabled,
            modifier = Modifier.size(if (compact) 54.dp else 64.dp), colors = IconButtonDefaults.filledIconToggleButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                checkedContainerColor = MaterialTheme.colorScheme.primaryContainer)) {
            SIcon(symbol, Modifier.size(if (compact) 23.dp else 26.dp),
                if (enabled) if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f), label)
        }
        Spacer(Modifier.height(if (compact) 4.dp else 9.dp))
        Text(label, style = MaterialTheme.typography.labelLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
