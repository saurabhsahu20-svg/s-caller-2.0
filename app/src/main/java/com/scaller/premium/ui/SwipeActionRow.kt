package com.scaller.premium.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Physical right calls and physical left opens a message composer, including in RTL layouts.
 * The row stays in its list. A gesture must end beyond 32% of its width (96–144 dp,
 * capped at 60% for narrow rows); crossing the threshold alone never triggers an action.
 * Horizontal touch-slop arbitration leaves taps and a parent's vertical scroll intact.
 * An optional tap action lets history rows open details while retaining the same
 * explicit call/message gestures. An unavailable number can still open its details.
 */
@Composable
fun SwipeActionRow(
    label: String,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    swipeEnabled: Boolean = true,
    onTap: (() -> Unit)? = null,
    onTapLabel: String? = null,
    messageEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val currentOnCall by rememberUpdatedState(onCall)
    val currentOnMessage by rememberUpdatedState(onMessage)
    val currentOnTap by rememberUpdatedState(onTap)
    val hasTapAction = onTap != null
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val minimumThreshold = with(density) { 96.dp.toPx() }
    val maximumThreshold = with(density) { 144.dp.toPx() }
    var widthPx by remember { mutableIntStateOf(0) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val threshold = (widthPx * .32f).coerceIn(minimumThreshold, maximumThreshold)
        .coerceAtMost(widthPx * .6f)
    val maximumOffset = widthPx * .6f
    val offset by animateFloatAsState(
        targetValue = if (dragging) dragDistance.coerceIn(if (messageEnabled) -maximumOffset else 0f, maximumOffset) else 0f,
        animationSpec = if (dragging) snap() else spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "Row returns after swipe",
    )

    Box(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .onSizeChanged { widthPx = it.width }
            .pointerInput(enabled, swipeEnabled, messageEnabled, hasTapAction, widthPx, minimumThreshold, maximumThreshold) {
                if (widthPx == 0 || (!enabled && !hasTapAction)) return@pointerInput
                var armedDirection = 0
                try {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragDistance = 0f
                            dragging = enabled && swipeEnabled
                            armedDirection = 0
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            // A disabled shortcut or unavailable number can still have
                            // an edit/details tap. Consume its horizontal drag after
                            // slop so finger-up cannot become that unrelated tap.
                            if (!enabled || !swipeEnabled) return@detectHorizontalDragGestures
                            // Keep the true distance even when the drawing reaches its limit,
                            // so pulling back to the origin always cancels the pending action.
                            dragDistance += amount
                            val nextDirection = when {
                                dragDistance >= threshold -> 1
                                messageEnabled && dragDistance <= -threshold -> -1
                                else -> 0
                            }
                            if (nextDirection != 0 && nextDirection != armedDirection) {
                                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            }
                            armedDirection = nextDirection
                        },
                        onDragEnd = {
                            val completedDirection = when {
                                enabled && swipeEnabled && dragDistance >= threshold -> 1
                                enabled && swipeEnabled && messageEnabled && dragDistance <= -threshold -> -1
                                else -> 0
                            }
                            dragDistance = 0f
                            dragging = false
                            armedDirection = 0
                            when (completedDirection) {
                                1 -> currentOnCall()
                                -1 -> currentOnMessage()
                            }
                        },
                        onDragCancel = {
                            dragDistance = 0f
                            dragging = false
                            armedDirection = 0
                        },
                    )
                } finally {
                    // A removed row, changed layout or interrupted pointer scope cannot act.
                    dragDistance = 0f
                    dragging = false
                }
            }
            .semantics {
                if (enabled) customActions = buildList {
                    add(CustomAccessibilityAction("Call $label") { currentOnCall(); true })
                    if (messageEnabled) add(CustomAccessibilityAction("Message $label") { currentOnMessage(); true })
                }
            }
            .clickable(enabled = enabled || onTap != null, onClickLabel = onTapLabel ?: "Call $label") {
                currentOnTap?.invoke() ?: currentOnCall()
            },
    ) {
        if (offset != 0f) {
            val callDirection = offset > 0f
            Box(
                Modifier.matchParentSize()
                    .background(if (callDirection) AcceptGreen else ElectricBlue)
                    .clearAndSetSemantics {},
                contentAlignment = if (callDirection) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight,
            ) {
                Column(
                    Modifier.padding(horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SIcon(if (callDirection) Symbol.PHONE else Symbol.MESSAGE, Modifier.size(24.dp), Color.White)
                    Spacer(Modifier.height(4.dp))
                    Text(if (callDirection) "Call" else "Message", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Box(
            Modifier.fillMaxWidth()
                // graphicsLayer uses physical pixels, so RTL never reverses these actions.
                .graphicsLayer { translationX = offset }
                .background(MaterialTheme.colorScheme.background),
        ) { content() }
    }
}
