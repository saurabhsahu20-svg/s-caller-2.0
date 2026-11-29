package com.scaller.premium.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.testutil.capturePreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Production keypad and physical gestures. Call/message callbacks only record fixture numbers. */
@RunWith(AndroidJUnit4::class)
class DialerNumberSwipeTest {
    @get:Rule val compose = createComposeRule()
    private val number = mutableStateOf("+15551230042")
    private val swipeEnabled = mutableStateOf(true)
    private val calls = mutableListOf<String>()
    private val messages = mutableListOf<String>()

    private fun show(fontScale: Float = 1f, rtl: Boolean = false) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                SCallerTheme("emerald") {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            DialerKeypad(
                                number = number.value,
                                onNumber = { number.value = it },
                                onCall = { calls += number.value },
                                hand = "off",
                                matches = emptyList(),
                                onPickMatch = {},
                                contactsAllowed = true,
                                onAllowContacts = {},
                                accountLabel = "System default SIM",
                                onChooseAccount = {},
                                onMessage = { messages += number.value },
                                onWhatsApp = {},
                                onTelegram = {},
                                onCallMatch = {},
                                onSearchContacts = {},
                                modifier = Modifier.width(360.dp).height(if (fontScale > 1f) 500.dp else 640.dp)
                                    .testTag("number-swipe-fixture"),
                                keypadHaptics = false,
                                swipeEnabled = swipeEnabled.value,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun swipeRight() = compose.onNodeWithTag("dialer-number").performTouchInput {
        swipe(Offset(width * .2f, centerY), Offset(width * .8f, centerY), 400)
    }

    private fun swipeLeft() = compose.onNodeWithTag("dialer-number").performTouchInput {
        swipe(Offset(width * .8f, centerY), Offset(width * .2f, centerY), 400)
    }

    private fun noAction() = compose.runOnIdle {
        assertTrue("No call from an unfinished/disabled gesture", calls.isEmpty())
        assertTrue("No composer from an unfinished/disabled gesture", messages.isEmpty())
    }

    private fun sameBounds(before: Rect, after: Rect) {
        assertEquals(before.left, after.left, 1f)
        assertEquals(before.top, after.top, 1f)
        assertEquals(before.width, after.width, 1f)
        assertEquals(before.height, after.height, 1f)
    }

    @Test
    fun rightAndLeftSwipesDispatchExactDraft_onlyOnRelease_once_withoutMovingKeypad() {
        val original = "+१ (५५५) १२३-००४२"
        number.value = original
        show()
        val field = compose.onNodeWithTag("dialer-number")
        field.assertTextContains(original)
        val keyBounds = compose.onNodeWithTag("dialer-key-5").fetchSemanticsNode().boundsInRoot
        val callBounds = compose.onNodeWithTag("dialer-call").fetchSemanticsNode().boundsInRoot
        field.performTouchInput {
            down(Offset(width * .2f, centerY))
            moveTo(Offset(width * .8f, centerY), delayMillis = 300)
        }
        noAction()
        capturePreview(compose.onNodeWithTag("number-swipe-fixture"), "feature-keypad-number-swipe-call.png")
        field.performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf(original), calls); assertTrue(messages.isEmpty()) }
        field.performTouchInput {
            down(Offset(width * .8f, centerY))
            moveTo(Offset(width * .2f, centerY), delayMillis = 300)
        }
        compose.runOnIdle { assertTrue(messages.isEmpty()) }
        capturePreview(compose.onNodeWithTag("number-swipe-fixture"), "feature-keypad-number-swipe-message.png")
        field.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(original), calls)
            assertEquals(listOf(original), messages)
            assertEquals("A gesture never rewrites the number", original, number.value)
        }
        sameBounds(keyBounds, compose.onNodeWithTag("dialer-key-5").fetchSemanticsNode().boundsInRoot)
        sameBounds(callBounds, compose.onNodeWithTag("dialer-call").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("dialer-number-editor").assertDoesNotExist()
    }

    @Test
    fun replacingDraftOrDisablingSwipesCancelsHeldGesture_andButtonsStayAvailable() {
        show()
        val screen = compose.onNodeWithTag("number-swipe-fixture")
        val frame = screen.fetchSemanticsNode().boundsInRoot
        val field = compose.onNodeWithTag("dialer-number").fetchSemanticsNode().boundsInRoot
        val start = Offset(field.left + field.width * .2f, field.center.y) - frame.topLeft
        val end = Offset(field.left + field.width * .8f, field.center.y) - frame.topLeft
        screen.performTouchInput { down(start); moveTo(end, delayMillis = 300) }
        compose.runOnIdle { number.value = "+15551230043" }
        screen.performTouchInput { up() }
        noAction()
        compose.onNodeWithTag("dialer-number").assertTextContains("+15551230043")

        screen.performTouchInput { down(start); moveTo(end, delayMillis = 300) }
        compose.runOnIdle { swipeEnabled.value = false }
        screen.performTouchInput { up() }
        swipeRight()
        swipeLeft()
        noAction()
        compose.onNodeWithTag("dialer-number-editor").assertDoesNotExist()
        compose.onNodeWithTag("dialer-call").performClick()
        compose.runOnIdle { assertEquals(listOf("+15551230043"), calls) }
        compose.runOnIdle { swipeEnabled.value = true }
        swipeLeft()
        compose.runOnIdle { assertEquals(listOf("+15551230043"), messages) }
    }

    @Test
    fun cancelledShortVerticalAndPulledBackDrags_doNotCallOrOpenEditor() {
        show()
        val field = compose.onNodeWithTag("dialer-number")
        field.performTouchInput {
            down(Offset(width * .2f, centerY))
            moveTo(Offset(width * .8f, centerY), delayMillis = 250)
            cancel()
        }
        field.performTouchInput { swipe(center, center + Offset(width * .15f, 0f), 300) }
        field.performTouchInput {
            swipe(Offset(width * .5f, height * .9f), Offset(width * .52f, height * .1f), 400)
        }
        field.performTouchInput {
            down(Offset(width * .2f, centerY))
            moveTo(Offset(width * .8f, centerY), delayMillis = 200)
            moveTo(Offset(width * .3f, centerY), delayMillis = 200)
            up()
        }
        noAction()
        compose.onNodeWithTag("dialer-number-editor").assertDoesNotExist()
        swipeRight()
        compose.runOnIdle { assertEquals(listOf(number.value), calls) }
    }

    @Test
    fun invalidAndServiceDraftsCannotSwipe_shortOrdinaryNumbersCanCall_andEditingNeverCalls() {
        show()
        for (draft in listOf("", "+", "*12", "*#06#", "1555,22", "12N34", "1555&body=x")) {
            compose.runOnIdle { number.value = draft }
            swipeRight()
            swipeLeft()
            compose.onNodeWithTag("dialer-number").performTouchInput {
                swipe(Offset(width * .5f, height * .9f), Offset(width * .52f, height * .1f), 400)
            }
            val actions = compose.onNodeWithTag("dialer-number").fetchSemanticsNode()
                .config.getOrNull(SemanticsActions.CustomActions).orEmpty()
            assertTrue("Unavailable swipe actions must not be advertised", actions.isEmpty())
            noAction()
            compose.onNodeWithTag("dialer-number-editor").assertDoesNotExist()
        }
        for (draft in listOf("1", "12")) {
            compose.runOnIdle { number.value = draft }
            val actions = compose.onNodeWithTag("dialer-number").fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
            assertEquals(listOf("Call $draft"), actions.map { it.label })
            swipeLeft()
            noAction()
            compose.onNodeWithTag("dialer-number-editor").assertDoesNotExist()
            swipeRight()
            compose.runOnIdle { assertEquals(listOf(draft), calls); calls.clear() }
        }
        compose.runOnIdle { number.value = "*#06#" }
        compose.onNodeWithTag("dialer-call").performClick()
        compose.runOnIdle { assertEquals(listOf("*#06#"), calls); calls.clear() }

        compose.runOnIdle { number.value = "+15551230044" }
        compose.onNodeWithTag("dialer-number").performTouchInput { click(center) }
        compose.onNodeWithTag("dialer-number-editor").assertIsDisplayed().assertTextContains("+15551230044")
        compose.onNodeWithTag("dialer-number-editor").performTextReplacement("+15551230045")
        compose.onNodeWithText("Use number").performClick()
        compose.onNodeWithTag("dialer-number").assertTextContains("+15551230045")
        noAction()
        compose.onNodeWithContentDescription("Clear number").performClick()
        compose.runOnIdle { assertEquals("", number.value) }
        noAction()
        compose.onNodeWithContentDescription("Edit phone number").performClick()
        compose.onNodeWithTag("dialer-number-editor").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        noAction()
    }

    @Test
    fun compactLargeFontAndRtlKeepPhysicalDirections_andCallControlsReachable() {
        show(fontScale = 1.6f, rtl = true)
        val frame = compose.onNodeWithTag("number-swipe-fixture").fetchSemanticsNode().boundsInRoot
        for (tag in listOf("dialer-number", "dialer-key-1", "dialer-key-0", "dialer-call", "dialer-backspace")) {
            val node = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode()
            val bounds = node.boundsInRoot
            assertTrue("$tag remains within the compact viewport", bounds.left >= frame.left - 1 &&
                bounds.top >= frame.top - 1 && bounds.right <= frame.right + 1 && bounds.bottom <= frame.bottom + 1)
        }
        assertEquals(1.6f, compose.onNodeWithTag("dialer-number").fetchSemanticsNode().layoutInfo.density.fontScale, .001f)
        capturePreview(compose.onNodeWithTag("number-swipe-fixture"), "feature-keypad-number-swipe-large-text.png")
        swipeRight()
        swipeLeft()
        compose.runOnIdle { assertEquals(listOf(number.value), calls); assertEquals(listOf(number.value), messages) }
        compose.onNodeWithTag("dialer-number").assertTextContains(number.value)
    }
}
