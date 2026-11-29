package com.scaller.premium.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.testutil.captureDisplayPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic callbacks only; live sensor/screen-off verification belongs to Telecom smoke. */
@RunWith(AndroidJUnit4::class)
class CallTouchProtectionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun manualLockBlocksTapsAndUnderlyingAccessibility_andRequiresDeliberateHoldToRecover() {
        val locked = mutableStateOf(false)
        var calls = 0
        var unlocks = 0
        compose.setContent {
            SCallerTheme("emerald") {
                CallTouchProtectedContent(false, locked.value, onUnlock = { unlocks++; locked.value = false }) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Button(onClick = { calls++ }) { Text("Sensitive call control") }
                    }
                }
            }
        }
        compose.onNodeWithText("Sensitive call control").assertIsDisplayed()
        compose.runOnIdle { locked.value = true }
        compose.onNodeWithText("Sensitive call control").assertDoesNotExist()
        compose.onNodeWithText("Touch lock is on").assertIsDisplayed()
        compose.onNodeWithTag("call-touch-shield").performTouchInput { click(center) }
        compose.onNodeWithTag("call-touch-unlock").performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, calls); assertEquals(0, unlocks); assertTrue(locked.value) }
        captureDisplayPreview("feature-call-touch-lock.png")
        compose.onNodeWithTag("call-touch-unlock").performTouchInput { longClick(durationMillis = 1200) }
        compose.runOnIdle { assertFalse(locked.value); assertEquals(1, unlocks); assertEquals(0, calls) }
        compose.onNodeWithTag("call-touch-shield").assertDoesNotExist()
        compose.onNodeWithText("Sensitive call control").assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, calls) }
    }

    @Test
    fun nearEarShieldHasNoTapBypass_andRestoresControlsWhenPhoneMovesAway() {
        val near = mutableStateOf(true)
        var calls = 0
        var unlocks = 0
        compose.setContent {
            SCallerTheme("emerald") {
                CallTouchProtectedContent(near.value, false, onUnlock = { unlocks++ }) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Button(onClick = { calls++ }) { Text("Another call control") }
                    }
                }
            }
        }
        compose.onNodeWithText("Near-ear protection").assertIsDisplayed()
        compose.onNodeWithText("Another call control").assertDoesNotExist()
        compose.onNodeWithTag("call-touch-unlock").assertDoesNotExist()
        compose.onNodeWithTag("call-touch-shield").performTouchInput { click(center); longClick(center, durationMillis = 1200) }
        compose.runOnIdle { assertEquals(0, calls); assertEquals(0, unlocks) }
        captureDisplayPreview("feature-call-near-ear-guard.png")
        compose.runOnIdle { near.value = false }
        compose.onNodeWithTag("call-touch-shield").assertDoesNotExist()
        compose.onNodeWithText("Another call control").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, calls); assertEquals(0, unlocks) }
    }

    @Test
    fun queuedCallActionsRecheckProtection_includingAccessibilityActionsAndExactCallIds() {
        val events = mutableListOf<String>()
        var blocked = true
        val original = CallPresentationActions(
            onAnswer = { events += "answer:$it" }, onDecline = { events += "decline:$it" },
            onEndCurrent = { events += "end-current:$it" }, onSelectCall = { events += "select:$it" },
            onMute = { events += "mute:$it" }, onKeypad = { events += "keypad" }, onAudio = { events += "audio" },
            onHold = { id, value -> events += "hold:$id:$value" },
            onSwap = { first, second -> events += "swap:$first:$second" },
            onMerge = { id, targets -> events += "merge:$id:${targets.joinToString()}" },
            onMergeConference = { events += "merge-conference:$it" }, onSwapConference = { events += "swap-conference:$it" },
            onAddCall = { events += "add" }, onManageParticipants = { events += "participants" },
            onDisconnect = { events += "disconnect:$it" },
        ).withTouchProtection { blocked }
        fun invokeEveryAction() {
            original.onAnswer("a"); original.onDecline("a"); original.onEndCurrent("a"); original.onSelectCall("a")
            original.onMute(true); original.onKeypad(); original.onAudio(); original.onHold("a", true)
            original.onSwap("a", "b"); original.onMerge("a", listOf("b")); original.onMergeConference("a")
            original.onSwapConference("a"); original.onAddCall(); original.onManageParticipants(); original.onDisconnect("a")
        }
        invokeEveryAction()
        assertTrue(events.isEmpty())
        blocked = false
        invokeEveryAction()
        assertEquals(listOf("answer:a", "decline:a", "end-current:a", "select:a", "mute:true", "keypad", "audio",
            "hold:a:true", "swap:a:b", "merge:a:b", "merge-conference:a", "swap-conference:a", "add", "participants", "disconnect:a"), events)
    }
}
