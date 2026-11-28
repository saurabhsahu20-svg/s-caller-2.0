package com.scaller.premium.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.telecom.CallInfo
import com.scaller.premium.telecom.CallStatus
import com.scaller.premium.telecom.CallUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** These real controls invoke counters only; no Telecom call is made by instrumentation. */
@RunWith(AndroidJUnit4::class)
class MultiCallControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun waitingSlideUsesHoldLabel_andBlocksActionsDuringAPendingOperation() {
        val waiting = mutableStateOf(call("waiting", CallStatus.RINGING).copy(answerRequiresHold = true))
        val pending = mutableStateOf(false)
        var answers = 0
        var declines = 0
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(320.dp)) {
                        IncomingCallActions(waiting.value, pending.value, true,
                            onAnswer = { answers++ }, onDecline = { declines++ })
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Slide right to hold and answer").assertIsEnabled()
        compose.onNodeWithTag("incoming-call-slider").performTouchInput {
            swipe(center, Offset(width * .95f, centerY), durationMillis = 350)
        }
        compose.runOnIdle { assertEquals(1, answers); assertEquals(0, declines); pending.value = true }
        compose.onNodeWithContentDescription("Slide right to hold and answer").assertIsNotEnabled()
        compose.onNodeWithTag("incoming-call-slider").performTouchInput {
            swipe(center, Offset(width * .95f, centerY), durationMillis = 350)
        }
        compose.runOnIdle {
            assertEquals("A second answer must not be sent during an operation", 1, answers)
            pending.value = false
            waiting.value = waiting.value.copy(canAnswer = false, answerRequiresHold = false)
        }
        compose.onNodeWithContentDescription("Slide right to answer").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Slide left to decline").assertIsEnabled()
        compose.onNodeWithTag("incoming-call-slider").performTouchInput {
            swipe(center, Offset(width * .05f, centerY), durationMillis = 350)
        }
        compose.runOnIdle { assertEquals(1, answers); assertEquals(1, declines) }
    }

    @Test
    fun pairControlsUseOnlyLiveEligibleIds_andDisableActionsDuringAnOperation() {
        val active = call("active", CallStatus.ACTIVE).copy(
            canHold = true,
            swappableCallIds = listOf("missing", "held"),
            conferenceableCallIds = listOf("active", "missing", "held", "held", "ended"),
        )
        val state = mutableStateOf(CallUiState(
            calls = listOf(active, call("held", CallStatus.HOLDING), call("ended", CallStatus.DISCONNECTED)),
            canAddCall = true,
        ))
        val events = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(340.dp)) {
                        MultiCallControls(state.value.calls.first(), state.value,
                            onHold = { events += "hold" },
                            onSwap = { first, second -> events += "swap:$first:$second" },
                            onMerge = { ids -> events += "merge:${ids.joinToString(":")}" },
                            onMergeConference = { events += "wrong-conference-merge" },
                            onSwapConference = { events += "wrong-conference-swap" },
                            onAddCall = { events += "add" },
                            onManageParticipants = { events += "wrong-participants" })
                    }
                }
            }
        }
        listOf("Hold", "Add call", "Swap calls", "Merge calls").forEach { label ->
            compose.onNodeWithContentDescription(label).assertIsEnabled().performTouchInput { click() }
        }
        val expected = listOf("hold", "add", "swap:active:held", "merge:held")
        compose.runOnIdle { assertEquals(expected, events); state.value = state.value.copy(operationInProgress = true) }
        listOf("Hold", "Add call", "Swap calls", "Merge calls").forEach { label ->
            compose.onNodeWithContentDescription(label).assertIsNotEnabled().performTouchInput { click() }
        }
        compose.runOnIdle {
            assertEquals(expected, events)
            state.value = state.value.copy(
                operationInProgress = false, canAddCall = false,
                calls = listOf(active.copy(swappableCallIds = listOf("missing"), conferenceableCallIds = listOf("active", "ended")),
                    call("held", CallStatus.HOLDING), call("ended", CallStatus.DISCONNECTED)),
            )
        }
        listOf("Add call", "Swap calls", "Merge calls").forEach { label ->
            compose.onNodeWithContentDescription(label).assertIsNotEnabled().performTouchInput { click() }
        }
        compose.runOnIdle { assertEquals("Missing, self and disconnected IDs cannot become action targets", expected, events) }
    }

    @Test
    fun conferenceControlsRouteToConferenceOperations_andParticipantManagement() {
        val conference = call("conference", CallStatus.ACTIVE).copy(
            isConference = true, canMergeConference = true, canSwapConference = true,
        )
        val events = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                MultiCallControls(conference, CallUiState(calls = listOf(conference)),
                    onHold = { events += "wrong-hold" },
                    onSwap = { _, _ -> events += "wrong-pair-swap" },
                    onMerge = { events += "wrong-pair-merge" },
                    onMergeConference = { events += "conference-merge" },
                    onSwapConference = { events += "conference-swap" },
                    onAddCall = { events += "wrong-add" },
                    onManageParticipants = { events += "participants" })
            }
        }
        compose.onNodeWithContentDescription("Swap calls").assertIsEnabled().performTouchInput { click() }
        compose.onNodeWithContentDescription("Merge calls").assertIsEnabled().performTouchInput { click() }
        compose.onNodeWithText("Manage participants").assertIsEnabled().performTouchInput { click() }
        compose.onNodeWithContentDescription("Add call").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("conference-swap", "conference-merge", "participants"), events) }
    }

    private fun call(id: String, state: CallStatus) = CallInfo(id, "Synthetic $id", "+15551230001", state = state)
}
