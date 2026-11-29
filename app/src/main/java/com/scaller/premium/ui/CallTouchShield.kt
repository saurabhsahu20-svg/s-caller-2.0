package com.scaller.premium.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Both touch and accessibility are scoped to the shield while controls are protected. */
@Composable
internal fun CallTouchProtectedContent(
    nearEar: Boolean,
    manuallyLocked: Boolean,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val blocked = nearEar || manuallyLocked
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(if (blocked) Modifier.clearAndSetSemantics {} else Modifier)) { content() }
        if (blocked) CallTouchShield(nearEar, onUnlock)
    }
}

/** Opaque in-app shield; never draws over another app or changes the phone's keyguard. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CallTouchShield(nearEar: Boolean, onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    val green = Color(0xFF76F3C6)
    val interaction = remember { MutableInteractionSource() }
    val configuration = LocalViewConfiguration.current
    val unlockConfiguration = remember(configuration) {
        object : ViewConfiguration by configuration { override val longPressTimeoutMillis: Long = 1000L }
    }
    Surface(color = Color.Black, contentColor = Color.White,
        modifier = modifier.fillMaxSize().testTag("call-touch-shield")
            .clickable(interactionSource = interaction, indication = null, onClick = {})) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            SIcon(Symbol.LOCK, Modifier.size(48.dp), green)
            Spacer(Modifier.height(24.dp))
            Text(if (nearEar) "Near-ear protection" else "Touch lock is on",
                style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(if (nearEar) "Move the phone away from your face to use call controls." else "Your call continues. Accidental touches are blocked.",
                style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                color = Color(0xFFCCDCD5))
            if (!nearEar) {
                Spacer(Modifier.height(36.dp))
                CompositionLocalProvider(LocalViewConfiguration provides unlockConfiguration) {
                    Surface(color = Color(0xFF143D30), contentColor = green, shape = RoundedCornerShape(28.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("call-touch-unlock")
                            .combinedClickable(role = Role.Button, onClick = {},
                                onLongClickLabel = "Unlock call controls", onLongClick = onUnlock)) {
                        Text("Hold to unlock", modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    }
                }
                Text("Hold for 1 second", modifier = Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.bodyMedium, color = Color(0xFFCCDCD5))
            }
        }
    }
}

/** Revalidates at invocation, including accessibility actions queued before a shield appears. */
internal fun CallPresentationActions.withTouchProtection(blocked: () -> Boolean): CallPresentationActions = copy(
    onAnswer = { if (!blocked()) onAnswer(it) },
    onDecline = { if (!blocked()) onDecline(it) },
    onEndCurrent = { if (!blocked()) onEndCurrent(it) },
    onSelectCall = { if (!blocked()) onSelectCall(it) },
    onMute = { if (!blocked()) onMute(it) },
    onKeypad = { if (!blocked()) onKeypad() },
    onAudio = { if (!blocked()) onAudio() },
    onHold = { id, held -> if (!blocked()) onHold(id, held) },
    onSwap = { first, second -> if (!blocked()) onSwap(first, second) },
    onMerge = { source, targets -> if (!blocked()) onMerge(source, targets) },
    onMergeConference = { if (!blocked()) onMergeConference(it) },
    onSwapConference = { if (!blocked()) onSwapConference(it) },
    onAddCall = { if (!blocked()) onAddCall() },
    onManageParticipants = { if (!blocked()) onManageParticipants() },
    onDisconnect = { if (!blocked()) onDisconnect(it) },
)
