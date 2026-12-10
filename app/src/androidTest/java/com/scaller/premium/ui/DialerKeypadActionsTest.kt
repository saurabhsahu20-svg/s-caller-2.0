package com.scaller.premium.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.data.SpeedDialEntry
import com.scaller.premium.testutil.captureDisplayPreview
import com.scaller.premium.testutil.capturePreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DialerKeypadActionsTest {
    @get:Rule val compose = createComposeRule()
    private val number = mutableStateOf("")
    private val assignments = mutableStateOf(mapOf(2 to SpeedDialEntry("Fixture Mom", "+15551230021")))
    private val lastOutgoing = mutableStateOf(false)
    private val speedActions = mutableListOf<Int>()
    private var calls = 0
    private var managers = 0
    private var pastes = 0
    private val saves = mutableListOf<String>()
    private var redials = 0

    private fun show() {
        compose.setContent {
            FixtureTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    DialerKeypad(
                        number.value, { number.value = it }, { calls++ }, "off",
                        matches = emptyList(), onPickMatch = {},
                        contactsAllowed = true, onAllowContacts = {},
                        accountLabel = "System default SIM", onChooseAccount = {},
                        onMessage = {}, onWhatsApp = {}, onTelegram = {},
                        onCallMatch = { calls++ }, onSearchContacts = {},
                        modifier = Modifier.width(360.dp).height(640.dp).testTag("dialer-actions-fixture"),
                        speedDialAssignments = assignments.value,
                        onSpeedDial = { speedActions += it },
                        onManageSpeedDial = { managers++ },
                        onPasteNumber = { pastes++ },
                        onSaveNumber = { saves += number.value },
                        onRedial = { redials++; number.value = "+15551230088" },
                        redialAvailable = lastOutgoing.value,
                        keypadHaptics = false,
                    )
                }
            }
        }
    }

    @Test fun firstDigitOneSurvivesClearingAndDialsOnlyAfterCallTap() {
        show()
        val one = compose.onNodeWithContentDescription("1")
        repeat(2) {
            compose.onNodeWithContentDescription("Clear number").assertDoesNotExist()
            one.assertIsDisplayed().assertIsEnabled().performTouchInput { click() }
            compose.runOnIdle { assertEquals("1", number.value); assertEquals(0, calls) }
            compose.onNodeWithContentDescription("Clear number").performTouchInput { click() }
        }
        for (digit in "15551230005") {
            compose.onNodeWithTag("dialer-key-$digit").performTouchInput { click() }
        }
        compose.runOnIdle { assertEquals("15551230005", number.value); assertEquals(0, calls) }
        compose.onNodeWithTag("dialer-call").assertIsEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, calls); assertTrue(speedActions.isEmpty()) }
    }

    @Test fun physicalTapAndLongPressHaveSeparateActions_andAEnteredDraftNeverSpeedDials() {
        show()
        compose.onNodeWithText("Hold 2–9 for speed dial").assertIsDisplayed()
        compose.onNodeWithContentDescription("Manage speed dial").performClick()
        compose.runOnIdle { assertEquals(1, managers); assertEquals("", number.value); assertEquals(0, calls) }
        capturePreview(compose.onNodeWithTag("dialer-actions-fixture"), "feature-keypad-speed-dial.png")

        compose.onNodeWithTag("dialer-key-2").performTouchInput { click() }
        compose.runOnIdle { assertEquals("2", number.value); assertTrue(speedActions.isEmpty()) }
        compose.onNodeWithTag("dialer-key-2").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals("2", number.value); assertTrue(speedActions.isEmpty()); assertEquals(0, calls) }

        compose.runOnIdle { number.value = "" }
        compose.onNodeWithTag("dialer-key-2").performTouchInput { longClick() }
        compose.onNodeWithTag("dialer-key-3").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(listOf(2, 3), speedActions); assertEquals("", number.value); assertEquals(0, calls) }
        compose.onNodeWithTag("dialer-key-0").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals("+", number.value); assertEquals(listOf(2, 3), speedActions) }
    }

    @Test fun replacingAnAssignmentOrDraftCancelsAHeldKey_withoutMovingItsTarget() {
        show()
        val screen = compose.onNodeWithTag("dialer-actions-fixture")
        val frame = screen.fetchSemanticsNode().boundsInRoot
        val key = compose.onNodeWithTag("dialer-key-2").fetchSemanticsNode().boundsInRoot
        val point = key.center - frame.topLeft
        screen.performTouchInput { down(point); advanceEventTime(100) }
        compose.runOnIdle { assignments.value = mapOf(2 to SpeedDialEntry("Different fixture", "+15551230022")) }
        screen.performTouchInput { advanceEventTime(900); up() }
        compose.runOnIdle { assertTrue(speedActions.isEmpty()); assertEquals("", number.value); assertEquals(0, calls) }
        assertSameBounds(key, compose.onNodeWithTag("dialer-key-2").fetchSemanticsNode().boundsInRoot)

        screen.performTouchInput { down(point); advanceEventTime(100) }
        compose.runOnIdle { number.value = "+15551230033" }
        screen.performTouchInput { advanceEventTime(900); up() }
        compose.runOnIdle { assertTrue(speedActions.isEmpty()); assertEquals("+15551230033", number.value); assertEquals(0, calls) }
        assertSameBounds(key, compose.onNodeWithTag("dialer-key-2").fetchSemanticsNode().boundsInRoot)

        compose.runOnIdle { number.value = "" }
        compose.onNodeWithTag("dialer-key-2").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(listOf(2), speedActions); assertEquals("", number.value) }
    }

    @Test fun numberUtilitiesAreExplicit_andSaveRejectsServiceCodesWhileLastOutgoingOnlyFills() {
        number.value = "*#06#"
        show()
        compose.onNodeWithContentDescription("More number actions").assertIsDisplayed().performClick()
        menuAction("Message").assertIsNotEnabled()
        menuAction("Save to contacts").performScrollTo().assertIsNotEnabled()
        menuAction("Last outgoing number").performScrollTo().assertIsNotEnabled()
        menuAction("Paste number").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, pastes); assertEquals("*#06#", number.value); assertTrue(saves.isEmpty()); assertEquals(0, calls) }

        val exactNumber = "+९१ (९८७६५) ४३२१०"
        compose.runOnIdle { number.value = exactNumber; lastOutgoing.value = true }
        compose.onNodeWithContentDescription("More number actions").performClick()
        menuAction("Save to contacts").performScrollTo().assertIsEnabled()
        captureDisplayPreview("feature-keypad-number-actions.png")
        menuAction("Save to contacts").performClick()
        compose.runOnIdle { assertEquals(listOf(exactNumber), saves); assertEquals(exactNumber, number.value); assertEquals(0, calls) }

        compose.onNodeWithContentDescription("More number actions").performClick()
        menuAction("Last outgoing number").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, redials); assertEquals("+15551230088", number.value); assertEquals(0, calls) }
        compose.onNodeWithTag("dialer-call").performClick()
        compose.runOnIdle { assertEquals(1, calls) }
    }

    @Test fun changingTheDraftDismissesOldActions_andMoreStaysInsideTheKeypad() {
        number.value = "+15551230041"
        show()
        val frame = compose.onNodeWithTag("dialer-actions-fixture").fetchSemanticsNode().boundsInRoot
        for (tag in listOf("dialer-call", "dialer-backspace", "dialer-more-actions")) {
            val bounds = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.left >= frame.left - 1 && bounds.top >= frame.top - 1 && bounds.right <= frame.right + 1 && bounds.bottom <= frame.bottom + 1)
        }
        compose.onNodeWithContentDescription("More number actions").performClick()
        compose.onNodeWithText("Number actions").assertIsDisplayed()
        compose.runOnIdle { number.value = "+15551230042" }
        compose.onNodeWithText("Number actions").assertDoesNotExist()
        compose.runOnIdle { assertTrue(saves.isEmpty()); assertEquals(0, pastes); assertEquals(0, redials); assertEquals(0, calls) }
    }

    private fun menuAction(label: String) = compose.onNode(
        hasText(label) and hasAnyAncestor(hasTestTag("dialer-number-actions")),
    )

    private fun assertSameBounds(expected: Rect, actual: Rect) {
        assertEquals(expected.left, actual.left, 1f)
        assertEquals(expected.top, actual.top, 1f)
        assertEquals(expected.width, actual.width, 1f)
        assertEquals(expected.height, actual.height, 1f)
    }

    @Composable private fun FixtureTheme(content: @Composable () -> Unit) {
        SCallerTheme("emerald") {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground, content = content)
        }
    }
}
