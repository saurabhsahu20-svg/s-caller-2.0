package com.scaller.premium.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scaller.premium.data.keypadCallReady
import com.scaller.premium.data.keypadMessageReady

/**
 * The displayed draft is the swipe target; it never selects a matching contact.
 * Ordinary numbers use the same call validation as the explicit Call button,
 * including short numeric addresses. Message keeps its own recipient readiness.
 * The explicit Call button continues to handle service codes and post-dial sequences.
 */
@Composable
internal fun DialerNumberCard(
    number: String,
    height: Dp,
    swipeEnabled: Boolean,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onClear: () -> Unit,
    onEdit: () -> Unit,
) {
    val callReady = keypadCallReady(number) && number.none { it in "*#,;" }
    val messageReady = keypadMessageReady(number)
    val hint = when {
        !swipeEnabled -> "Tap to edit number"
        number.isBlank() -> "Type a number to swipe"
        number.any { it in "*#,;" } -> "Use the Call button"
        !callReady -> "Enter a phone number to swipe"
        !messageReady -> "Swipe right to call"
        else -> "Right: call · Left: message"
    }
    val visibleHint = if (swipeEnabled && callReady && messageReady) "Call → · ← Message" else hint
    // Replacing, clearing or externally importing a draft discards its pointer
    // scope; an old finger-up cannot call either the previous or new number.
    key(number) {
        SwipeActionRow(
            label = number,
            onCall = onCall,
            onMessage = onMessage,
            enabled = callReady,
            swipeEnabled = swipeEnabled,
            messageEnabled = messageReady,
            onTap = onEdit,
            onTapLabel = "Edit typed phone number",
            modifier = Modifier.fillMaxWidth().height(height).testTag("dialer-number")
                // This fixed number display has no vertical-scroll action. Lock
                // vertical drags so they cannot become taps on Edit or Clear;
                // the separate horizontal detector still owns call/message.
                .pointerInput(Unit) {
                    detectVerticalDragGestures { change, _ -> change.consume() }
                }
                .semantics {
                    contentDescription = "Phone number"
                    stateDescription = hint
                },
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().height(height).testTag("dialer-number-card"),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(Modifier.fillMaxSize().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (number.isNotEmpty()) {
                        IconButton(onClick = onClear, modifier = Modifier.size(48.dp)) {
                            SIcon(Symbol.CLOSE, description = "Clear number")
                        }
                    } else {
                        Spacer(Modifier.size(48.dp))
                    }
                    Column(
                        Modifier.weight(1f).padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    ) {
                        BasicText(
                            text = number.ifEmpty { "Enter a number" },
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.headlineMedium.copy(
                                color = if (number.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                textDirection = TextDirection.Ltr,
                                letterSpacing = .2.sp,
                                lineHeight = TextUnit.Unspecified,
                            ),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = TextAutoSize.StepBased(
                                minFontSize = 18.sp,
                                maxFontSize = if (number.isEmpty()) 20.sp else 28.sp,
                                stepSize = 1.sp,
                            ),
                        )
                        Text(
                            visibleHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = onEdit,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.widthIn(min = 48.dp).semantics { contentDescription = "Edit phone number" }) {
                        Text("Edit", maxLines = 1)
                    }
                }
            }
        }
    }
}
