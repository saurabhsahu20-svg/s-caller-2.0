package com.scaller.premium.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Compose input events; action callbacks only count, never call or send a message. */
@RunWith(AndroidJUnit4::class)
class SwipeActionRowTest {
    @get:Rule val compose = createComposeRule()

    private val calls = AtomicInteger()
    private val messages = AtomicInteger()
    private val taps = AtomicInteger()
    private lateinit var parentScroll: ScrollState

    @Composable
    private fun TestRow(enabled: Boolean, swipeEnabled: Boolean, withButtons: Boolean, messageEnabled: Boolean, withTap: Boolean) {
        SwipeActionRow(
            label = LABEL,
            onCall = { calls.incrementAndGet() },
            onMessage = { messages.incrementAndGet() },
            modifier = Modifier.width(320.dp).testTag(ROW),
            enabled = enabled,
            swipeEnabled = swipeEnabled,
            messageEnabled = messageEnabled,
            onTap = if (withTap) ({ taps.incrementAndGet(); Unit }) else null,
        ) {
            Box(
                Modifier.fillMaxWidth().height(96.dp).testTag(CONTENT),
                contentAlignment = Alignment.Center,
            ) {
                if (withButtons) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(LABEL, Modifier.weight(1f))
                        IconButton(onClick = { calls.incrementAndGet() }, modifier = Modifier.testTag(CALL_BUTTON)) { Text("Call") }
                        IconButton(onClick = { messages.incrementAndGet() }, modifier = Modifier.testTag(MESSAGE_BUTTON)) { Text("Message") }
                    }
                } else {
                    Text(LABEL)
                }
            }
        }
    }

    private fun showRow(
        direction: LayoutDirection = LayoutDirection.Ltr,
        enabled: Boolean = true,
        scrollable: Boolean = false,
        swipeEnabled: Boolean = true,
        withButtons: Boolean = false,
        messageEnabled: Boolean = true,
        withTap: Boolean = false,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (scrollable) {
                            parentScroll = rememberScrollState()
                            Column(Modifier.width(320.dp).height(280.dp).verticalScroll(parentScroll)) {
                                TestRow(enabled, swipeEnabled, withButtons, messageEnabled, withTap)
                                Spacer(Modifier.height(640.dp))
                            }
                        } else {
                            TestRow(enabled, swipeEnabled, withButtons, messageEnabled, withTap)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun swipeRight() = compose.onNodeWithTag(ROW).performTouchInput {
        swipe(Offset(width * .2f, centerY), Offset(width * .8f, centerY), durationMillis = 400)
    }

    private fun swipeLeft() = compose.onNodeWithTag(ROW).performTouchInput {
        swipe(Offset(width * .8f, centerY), Offset(width * .2f, centerY), durationMillis = 400)
    }

    private fun contentBounds(): Rect =
        compose.onNodeWithTag(CONTENT, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun assertCounts(callCount: Int, messageCount: Int) = compose.runOnIdle {
        assertEquals("Call callback count", callCount, calls.get())
        assertEquals("Message callback count", messageCount, messages.get())
    }

    private fun assertRebounded(original: Rect) {
        compose.waitForIdle()
        val after = contentBounds()
        assertEquals("Row content returned to its original left edge", original.left, after.left, 1f)
        assertEquals("Row remains at its original width", original.width, after.width, 1f)
        assertEquals("Row remains in the list", original.top, after.top, 1f)
    }

    @Test
    fun rightSwipeActsOnlyOnRelease_once_andRebounds() {
        showRow()
        val original = contentBounds()
        compose.onNodeWithTag(ROW).performTouchInput {
            down(position = Offset(width * .2f, centerY))
            moveTo(position = Offset(width * .5f, centerY), delayMillis = 100)
            moveTo(position = Offset(width * .8f, centerY), delayMillis = 100)
        }
        assertCounts(0, 0) // Crossing the threshold while held must not place a call.
        compose.onNodeWithTag(ROW).performTouchInput { up() }
        assertCounts(1, 0) // Also detects an accidental second action from row click.
        assertRebounded(original)
    }

    @Test
    fun leftSwipeMessages_once_andSameRowCanBeUsedAgain() {
        showRow()
        val original = contentBounds()
        swipeLeft()
        assertCounts(0, 1)
        assertRebounded(original)
        swipeRight()
        assertCounts(1, 1)
        assertRebounded(original)
        swipeLeft()
        assertCounts(1, 2)
        assertRebounded(original)
    }

    @Test
    fun disabledMessageDirectionHasNoFeedbackOrAction_andDoesNotBecomeATap() {
        showRow(messageEnabled = false)
        val original = contentBounds()
        val actions = compose.onNodeWithTag(ROW).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Call $LABEL"), actions.map { it.label })
        compose.onNodeWithTag(ROW).performTouchInput {
            down(Offset(width * .8f, centerY))
            moveTo(Offset(width * .2f, centerY), delayMillis = 300)
        }
        assertCounts(0, 0)
        assertRebounded(original) // A disabled left action does not reveal Message.
        compose.onNodeWithTag(ROW).performTouchInput { up() }
        assertCounts(0, 0) // In particular, finger-up must not invoke tap-to-call.
        swipeRight()
        assertCounts(1, 0)
        assertRebounded(original)
        compose.onNodeWithTag(ROW).performTouchInput { click() }
        assertCounts(2, 0)
    }

    @Test
    fun partialSwipes_andCrossingThenPullingBack_doNotAct() {
        showRow()
        val original = contentBounds()
        // 48 dp is above touch slop but below this row's 102.4 dp action threshold.
        for (direction in listOf(-1f, 1f)) {
            compose.onNodeWithTag(ROW).performTouchInput {
                swipe(center, center + Offset(width * .15f * direction, 0f), durationMillis = 300)
            }
            assertCounts(0, 0)
            assertRebounded(original)
        }
        compose.onNodeWithTag(ROW).performTouchInput {
            down(position = Offset(width * .2f, centerY))
            moveTo(position = Offset(width * .8f, centerY), delayMillis = 200)
            moveTo(position = Offset(width * .35f, centerY), delayMillis = 200)
            up()
        }
        assertCounts(0, 0)
        assertRebounded(original)
    }

    @Test
    fun cancelledSwipePastThreshold_doesNotAct_andRowRemainsReusable() {
        showRow()
        val original = contentBounds()
        compose.onNodeWithTag(ROW).performTouchInput {
            down(position = Offset(width * .2f, centerY))
            moveTo(position = Offset(width * .8f, centerY), delayMillis = 250)
            cancel()
        }
        assertCounts(0, 0)
        assertRebounded(original)
        swipeLeft()
        assertCounts(0, 1)
        assertRebounded(original)
    }

    @Test
    fun verticalGestureScrollsParent_withoutCallingOrMessaging() {
        showRow(scrollable = true)
        compose.onNodeWithTag(ROW).performTouchInput {
            // A small horizontal drift must not steal this vertical list scroll.
            swipe(
                Offset(width * .5f, height * .9f),
                Offset(width * .53f, height * .1f),
                durationMillis = 400,
            )
        }
        assertCounts(0, 0)
        compose.runOnIdle { assertTrue("The parent actually scrolled", parentScroll.value > 0) }
    }

    @Test
    fun physicalDirectionsStayRightCallLeftMessage_inRtl() {
        showRow(direction = LayoutDirection.Rtl)
        val original = contentBounds()
        swipeRight()
        assertCounts(1, 0)
        assertRebounded(original)
        swipeLeft()
        assertCounts(1, 1)
        assertRebounded(original)
    }

    @Test
    fun accessibilityActionsAreLabelled_andTapStillCallsOnce() {
        showRow()
        val actions = compose.onNodeWithTag(ROW).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Call $LABEL", "Message $LABEL"), actions.map { it.label })
        compose.runOnIdle {
            assertTrue(actions.single { it.label == "Call $LABEL" }.action())
            assertTrue(actions.single { it.label == "Message $LABEL" }.action())
        }
        assertCounts(1, 1)
        compose.onNodeWithTag(ROW).performTouchInput { click() }
        assertCounts(2, 1)
    }

    @Test
    fun disabledRowHasNoActionableGesturesOrAccessibilityActions() {
        showRow(enabled = false)
        val actions = compose.onNodeWithTag(ROW).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)
        assertTrue(actions.isNullOrEmpty())
        swipeRight()
        swipeLeft()
        compose.onNodeWithTag(ROW).performTouchInput { click() }
        assertCounts(0, 0)
    }

    @Test
    fun unavailableNumberKeepsExplicitTap_withoutTurningHorizontalDragsIntoTaps() {
        showRow(enabled = false, withTap = true)
        val original = contentBounds()
        swipeRight()
        swipeLeft()
        assertCounts(0, 0)
        compose.runOnIdle { assertEquals(0, taps.get()) }
        assertRebounded(original)
        compose.onNodeWithTag(ROW).performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, taps.get()) }
        assertCounts(0, 0)
    }

    @Test
    fun disabledSwipesKeepTapAccessibilityAndChildButtonsWorking() {
        showRow(swipeEnabled = false, withButtons = true)
        val original = contentBounds()
        swipeRight()
        swipeLeft()
        assertCounts(0, 0)
        assertRebounded(original)

        compose.onNodeWithTag(ROW).performTouchInput { click(Offset(width * .2f, centerY)) }
        assertCounts(1, 0)
        val actions = compose.onNodeWithTag(ROW).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle {
            assertTrue(actions.single { it.label == "Call $LABEL" }.action())
            assertTrue(actions.single { it.label == "Message $LABEL" }.action())
        }
        assertCounts(2, 1)
        compose.onNodeWithTag(CALL_BUTTON).performTouchInput { click() }
        assertCounts(3, 1)
        compose.onNodeWithTag(MESSAGE_BUTTON).performTouchInput { click() }
        assertCounts(3, 2)
    }

    private companion object {
        const val ROW = "swipe-row"
        const val CONTENT = "swipe-row-content"
        const val LABEL = "Test caller"
        const val CALL_BUTTON = "row-call-button"
        const val MESSAGE_BUTTON = "row-message-button"
    }
}
