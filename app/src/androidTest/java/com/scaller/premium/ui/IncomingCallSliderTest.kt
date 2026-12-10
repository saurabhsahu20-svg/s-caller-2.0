package com.scaller.premium.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.telecom.CallInfo
import com.scaller.premium.telecom.CallStatus
import com.scaller.premium.testutil.capturePreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** These callbacks record exact call IDs. They never call Telecom. */
@RunWith(AndroidJUnit4::class)
class IncomingCallSliderTest {
    @get:Rule val compose = createComposeRule()
    private val incoming = mutableStateOf(CallInfo("first", "Synthetic caller", "+15551230001", state = CallStatus.RINGING))
    private val pending = mutableStateOf(false)
    private val events = mutableListOf<String>()

    private fun show(direction: LayoutDirection = LayoutDirection.Ltr, largeFont: Boolean = false) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides direction,
                LocalDensity provides Density(density.density, if (largeFont) 1.8f else density.fontScale),
            ) {
                SCallerTheme("emerald") {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
                        Column(Modifier.width(if (largeFont) 280.dp else 320.dp).heightIn(max = 380.dp)
                            .verticalScroll(rememberScrollState()).testTag("incoming-slider-fixture")) {
                            val call = incoming.value
                            IncomingCallActions(call, pending.value, call.answerRequiresHold,
                                onAnswer = { events += "answer:${call.id}" }, onDecline = { events += "decline:${call.id}" })
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun slide(right: Boolean) = compose.onNodeWithTag("incoming-call-slider").performTouchInput {
        swipe(center, Offset(width * if (right) .95f else .05f, centerY), durationMillis = 350)
    }
    private fun assertEvents(vararg expected: String) = compose.runOnIdle { assertEquals(expected.toList(), events) }

    @Test fun rightSlideAnswersBeforeRelease_andSuppressesAnImmediateSecondGesture() {
        show()
        compose.onNodeWithTag("incoming-call-slider").performTouchInput {
            down(center); moveTo(Offset(width * .95f, centerY), delayMillis = 200)
        }
        assertEvents("answer:first")
        compose.onNodeWithTag("incoming-call-slider").performTouchInput { up() }
        assertEvents("answer:first")
        slide(false)
        assertEvents("answer:first")
    }

    @Test fun leftSlideRejectsOnlyTheCurrentRingingCall() {
        show()
        slide(false)
        assertEvents("decline:first")
    }

    @Test fun tap_shortSlide_andReturningToCentre_doNotAct() {
        show()
        compose.onNodeWithTag("incoming-call-slider").performTouchInput { click() }
        compose.onNodeWithTag("incoming-call-slider").performTouchInput {
            swipe(center, center + Offset(width * .12f, 0f), durationMillis = 250)
        }
        compose.onNodeWithTag("incoming-call-slider").performTouchInput {
            down(center)
            // Reverse before the answer threshold: incomplete slides never answer.
            moveTo(Offset(width * .61f, centerY), delayMillis = 200)
            moveTo(center, delayMillis = 200)
            up()
        }
        assertEvents()
    }

    @Test fun cancelled_vertical_andOffHandleGestures_doNotAct() {
        show()
        compose.onNodeWithTag("incoming-call-slider").performTouchInput {
            down(center); moveTo(Offset(width * .61f, centerY), delayMillis = 200); cancel()
        }
        compose.onNodeWithTag("incoming-call-slider").performTouchInput {
            swipe(center, Offset(centerX + 2f, height * .05f), durationMillis = 250)
        }
        compose.onNodeWithTag("incoming-call-slider").performTouchInput {
            swipe(Offset(width * .05f, centerY), Offset(width * .95f, centerY), durationMillis = 250)
        }
        assertEvents()
        slide(false)
        assertEvents("decline:first")
    }

    @Test fun unavailableAnswer_stillAllowsDeliberateDecline_withoutAnswering() {
        incoming.value = incoming.value.copy(canAnswer = false)
        show()
        compose.onNodeWithContentDescription("Slide right to answer").assertIsNotEnabled()
        slide(true)
        assertEvents()
        slide(false)
        assertEvents("decline:first")
    }

    @Test fun changedCallIdCancelsHeldGesture_andAFreshGestureUsesTheNewId() {
        show()
        compose.onNodeWithTag("incoming-call-slider").performTouchInput {
            down(center); moveTo(Offset(width * .61f, centerY), delayMillis = 200)
        }
        compose.runOnIdle { incoming.value = incoming.value.copy(id = "second", number = "+15551230002") }
        compose.onNodeWithTag("incoming-call-slider").performTouchInput { up() }
        assertEvents()
        slide(false)
        assertEvents("decline:second")
    }

    @Test fun operationAndCallStateChangesCancelGestures_andCannotDisconnectAnActiveCall() {
        show()
        compose.onNodeWithTag("incoming-call-slider").performTouchInput {
            down(center); moveTo(Offset(width * .05f, centerY), delayMillis = 200)
        }
        compose.runOnIdle { pending.value = true }
        compose.onNodeWithTag("incoming-call-slider").performTouchInput { up() }
        slide(true); slide(false)
        assertEvents()
        compose.runOnIdle { pending.value = false; incoming.value = incoming.value.copy(state = CallStatus.ACTIVE) }
        slide(false)
        assertEvents()
    }

    @Test fun physicalRightStillAnswersInRtl_andWaitingLabelIsReadableAtLargeFont() {
        incoming.value = incoming.value.copy(answerRequiresHold = true)
        show(direction = LayoutDirection.Rtl, largeFont = true)
        compose.onNodeWithContentDescription("Slide right to hold and answer").assertIsDisplayed().assertIsEnabled()
        capturePreview(compose.onNodeWithTag("incoming-slider-fixture"), "feature-incoming-slider.png")
        slide(true)
        assertEvents("answer:first")
    }

    @Test fun accessibilityOffersTheSameGuardedActions_withoutAnAccidentalTapAction() {
        show()
        val config = compose.onNodeWithTag("incoming-call-slider").fetchSemanticsNode().config
        assertEquals(null, config.getOrNull(SemanticsActions.OnClick))
        val actions = config.getOrNull(SemanticsActions.CustomActions)
        assertNotNull(actions)
        compose.runOnIdle {
            assertEquals(true, actions!!.single { it.label == "Answer" }.action())
            assertEquals(false, actions.single { it.label == "Decline" }.action())
        }
        assertEvents("answer:first")
    }
}
