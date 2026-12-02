package com.scaller.premium.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.delay
import kotlin.math.abs

private class IncomingGestureState {
    var distance by mutableFloatStateOf(0f)
    var dragging by mutableStateOf(false)
    var sent by mutableStateOf(false)
    var withinTrack by mutableStateOf(true)
}

/**
 * A physical right/left slide from the centre answers/rejects one ringing call.
 * A deliberate right slide answers as soon as it passes the threshold (without
 * requiring finger release). Decline still requires release for safety. Taps,
 * short swipes, extra pointers and vertical scrolls cannot act; a changed call
 * cancels an unfinished drag.
 */
@Composable
fun IncomingCallSlider(
    callId: String,
    answerLabel: String,
    answerEnabled: Boolean,
    enabled: Boolean,
    operationInProgress: Boolean,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val gesture = remember(callId, answerEnabled, enabled, operationInProgress) { IncomingGestureState() }
    val currentAnswer by rememberUpdatedState(onAnswer)
    val currentDecline by rememberUpdatedState(onDecline)
    val currentEnabled by rememberUpdatedState(enabled && !operationInProgress)
    val currentAnswerEnabled by rememberUpdatedState(answerEnabled)
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    var widthPx by remember { mutableIntStateOf(0) }
    val thumbRadius = with(density) { 40.dp.toPx() }
    val edgeInset = with(density) { 42.dp.toPx() }
    val minimumTravel = with(density) { 48.dp.toPx() }
    val maxTravel = (widthPx / 2f - edgeInset).coerceAtLeast(1f)
    val threshold = (maxTravel * .60f).coerceAtLeast(minimumTravel).coerceAtMost(maxTravel * .85f)
    val canInteract = enabled && !operationInProgress && !gesture.sent
    val direction = when {
        gesture.withinTrack && gesture.distance >= threshold && answerEnabled -> 1
        gesture.withinTrack && gesture.distance <= -threshold -> -1
        else -> 0
    }
    val offset by animateFloatAsState(
        if (gesture.dragging) gesture.distance.coerceIn(-maxTravel, maxTravel) else 0f,
        animationSpec = if (gesture.dragging) snap() else spring(dampingRatio = 1f),
        label = "Incoming slider return",
    )

    fun dispatch(answer: Boolean): Boolean {
        if (!currentEnabled || gesture.sent || (answer && !currentAnswerEnabled)) return false
        gesture.sent = true
        gesture.dragging = false
        gesture.distance = 0f
        if (answer) currentAnswer() else currentDecline()
        return true
    }

    // Suppress repeated releases while Telecom catches up. If the controller
    // declines an action without changing state, a deliberate retry remains possible.
    LaunchedEffect(gesture.sent) {
        if (gesture.sent) { delay(1800); gesture.sent = false }
    }

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().height(88.dp)
                .testTag("incoming-call-slider")
                .clip(RoundedCornerShape(44.dp))
                .background(colors.surfaceVariant)
                .border(1.dp, colors.outlineVariant, RoundedCornerShape(44.dp))
                .onSizeChanged { widthPx = it.width }
                .pointerInput(callId, answerEnabled, enabled, operationInProgress, widthPx, density) {
                    if (!enabled || operationInProgress || widthPx == 0) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (gesture.sent || abs(down.position.x - size.width / 2f) > thumbRadius ||
                            abs(down.position.y - size.height / 2f) > thumbRadius) return@awaitEachGesture
                        var horizontal = false
                        var armed = 0
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed || event.changes.any { it.id != down.id && it.pressed }) break
                                val x = change.position.x - down.position.x
                                val y = change.position.y - down.position.y
                                if (!change.pressed) {
                                    if (horizontal && event.type == PointerEventType.Release && change.previousPressed && abs(y) <= thumbRadius) {
                                        change.consume()
                                        // Answer may already have been sent at the right threshold;
                                        // dispatch() guards duplicate requests from release.
                                        if (x >= threshold) dispatch(true)
                                        else if (x <= -threshold) dispatch(false)
                                    }
                                    break
                                }
                                if (!horizontal) {
                                    if (abs(y) > viewConfiguration.touchSlop && abs(y) >= abs(x)) break
                                    horizontal = abs(x) > viewConfiguration.touchSlop && abs(x) > abs(y)
                                }
                                if (horizontal) {
                                    change.consume()
                                    gesture.dragging = true
                                    gesture.distance = x
                                    gesture.withinTrack = abs(y) <= thumbRadius
                                    val next = when {
                                        x >= threshold && answerEnabled && abs(y) <= thumbRadius -> 1
                                        x <= -threshold && abs(y) <= thumbRadius -> -1
                                        else -> 0
                                    }
                                    if (next != 0 && next != armed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                    armed = next
                                    if (next == 1 && dispatch(true)) {
                                        // Do not wait for ACTION_UP. The controller will safely
                                        // validate this exact still-ringing call and handle Hold.
                                        break
                                    }
                                }
                            }
                        } finally {
                            gesture.dragging = false
                            gesture.distance = 0f
                            gesture.withinTrack = true
                        }
                    }
                }
                .semantics {
                    contentDescription = "Incoming call slider"
                    stateDescription = when {
                        operationInProgress || gesture.sent -> "Updating call"
                        answerEnabled -> "Slide right to ${answerLabel.lowercase()}. Slide left to decline."
                        else -> "Answer unavailable. Slide left to decline."
                    }
                    if (!canInteract) disabled()
                    customActions = if (canInteract) buildList {
                        if (answerEnabled) add(CustomAccessibilityAction(answerLabel) { dispatch(true) })
                        add(CustomAccessibilityAction("Decline") { dispatch(false) })
                    } else emptyList()
                },
            contentAlignment = Alignment.Center,
        ) {
            // Absolute positions keep physical right/left consistent in RTL locales.
            Box(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
                SIcon(Symbol.END_CALL, Modifier.align(AbsoluteAlignment.CenterLeft), DeclineRed.copy(alpha = if (canInteract) 1f else .4f))
                SIcon(Symbol.PHONE, Modifier.align(AbsoluteAlignment.CenterRight), colors.primary.copy(alpha = if (canInteract && answerEnabled) 1f else .4f))
            }
            Box(
                Modifier.size(64.dp).graphicsLayer { translationX = offset }
                    .clip(CircleShape).background(when {
                        gesture.distance < -threshold / 2 -> DeclineRed
                        gesture.distance > threshold / 2 && answerEnabled -> colors.primary
                        else -> colors.onSurface
                    }),
                contentAlignment = Alignment.Center,
            ) {
                SIcon(if (gesture.distance < -threshold / 2) Symbol.END_CALL else Symbol.PHONE,
                    Modifier.size(28.dp), if (gesture.distance < -threshold / 2) Color.White else colors.background)
            }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("‹ Decline", Modifier.weight(1f).semantics {
                    contentDescription = "Slide left to decline"
                    if (!canInteract) disabled()
                }, style = MaterialTheme.typography.labelLarge, color = DeclineRed, textAlign = TextAlign.Start)
                Text("$answerLabel ›", Modifier.weight(1f).semantics {
                    contentDescription = if (answerLabel == "Hold & answer") "Slide right to hold and answer" else "Slide right to answer"
                    if (!canInteract || !answerEnabled) disabled()
                }, style = MaterialTheme.typography.labelLarge,
                    color = if (canInteract && answerEnabled) colors.primary else colors.onSurfaceVariant, textAlign = TextAlign.End)
            }
        }
        Text(when {
            operationInProgress || gesture.sent -> "Updating call…"
            direction == 1 -> "Answering…"
            direction == -1 -> "Release to decline"
            else -> "Slide the phone icon"
        }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
    }
}
