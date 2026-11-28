package com.scaller.premium.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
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
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.data.dialerContactMatches
import com.scaller.premium.testutil.capturePreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DialerKeypadStabilityTest {
    @get:Rule val compose = createComposeRule()

    private val contacts = (1L..8L).map {
        ContactEntry(it, "Fixture contact $it", "+1555123000$it", null)
    }

    @Test
    fun matchesAppearingDoNotMoveKeysOrSelectContact_underRepeatedPhysicalTaps() {
        val number = mutableStateOf("9")
        val results = mutableStateOf(contacts)
        var selected = 0
        var calls = 0
        compose.setContent {
            KeypadFixtureTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    DialerKeypad(
                        number.value, { number.value = it }, { calls++ }, "off",
                        matches = if (number.value.length >= 2) results.value else emptyList(),
                        onPickMatch = { selected++; number.value = it.number },
                        contactsAllowed = true, onAllowContacts = {},
                        accountLabel = "System default SIM", onChooseAccount = {},
                        onMessage = {}, onWhatsApp = {}, onTelegram = {},
                        onCallMatch = { calls++ }, onSearchContacts = {},
                        modifier = Modifier.width(360.dp).height(580.dp).testTag("dialer-screen"),
                    )
                }
            }
        }
        val screen = compose.onNodeWithTag("dialer-screen")
        val initialKey = compose.onNodeWithTag("dialer-key-5").fetchSemanticsNode().boundsInRoot
        val initialCall = compose.onNodeWithTag("dialer-call").fetchSemanticsNode().boundsInRoot
        val initialPreview = compose.onNodeWithTag("dialer-match-preview").fetchSemanticsNode().boundsInRoot
        val touch = initialKey.center - screen.fetchSemanticsNode().boundsInRoot.topLeft

        screen.performTouchInput { click(touch) }
        compose.runOnIdle { assertEquals("95", number.value) }
        compose.onNodeWithText("8 matches").assertIsDisplayed()
        compose.onNodeWithText("Fixture contact 1").assertIsDisplayed()
        compose.onNodeWithText("Fixture contact 2").assertDoesNotExist()
        assertSameBounds(initialPreview, compose.onNodeWithTag("dialer-match-preview").fetchSemanticsNode().boundsInRoot)
        assertSameBounds(initialKey, compose.onNodeWithTag("dialer-key-5").fetchSemanticsNode().boundsInRoot)
        assertSameBounds(initialCall, compose.onNodeWithTag("dialer-call").fetchSemanticsNode().boundsInRoot)

        // Repeat the same physical tap after results appear: it must still be 5.
        screen.performTouchInput { click(touch) }
        compose.runOnIdle {
            assertEquals("955", number.value)
            assertEquals(0, selected)
            assertEquals(0, calls)
        }
        for (updatedResults in listOf(contacts.take(1), emptyList())) {
            compose.runOnIdle { results.value = updatedResults }
            assertSameBounds(initialKey, compose.onNodeWithTag("dialer-key-5").fetchSemanticsNode().boundsInRoot)
            assertSameBounds(initialCall, compose.onNodeWithTag("dialer-call").fetchSemanticsNode().boundsInRoot)
            assertSameBounds(initialPreview, compose.onNodeWithTag("dialer-match-preview").fetchSemanticsNode().boundsInRoot)
            compose.runOnIdle { assertEquals("955", number.value) }
        }
        compose.runOnIdle { results.value = contacts }
        assertInside(screen.fetchSemanticsNode().boundsInRoot, initialCall)
        capturePreview(screen, "feature-keypad-stable-matches.png")
    }

    @Test
    fun compactLargeFontKeepsCallAndBackspaceReachable_andPreservesMessageAction() {
        val number = mutableStateOf("+15551230001")
        var messages = 0
        var calls = 0
        var calledMatch: ContactEntry? = null
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.6f)) {
                KeypadFixtureTheme {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        DialerKeypad(
                            number.value, { number.value = it }, { calls++ }, "right",
                            matches = contacts, onPickMatch = { number.value = it.number },
                            contactsAllowed = true, onAllowContacts = {},
                            accountLabel = "System default SIM", onChooseAccount = {},
                            onMessage = { messages++ }, onWhatsApp = {}, onTelegram = {},
                            onCallMatch = { calledMatch = it }, onSearchContacts = {},
                            modifier = Modifier.width(360.dp).height(500.dp).testTag("dialer-screen"),
                        )
                    }
                }
            }
        }
        val screen = compose.onNodeWithTag("dialer-screen")
        val frame = screen.fetchSemanticsNode().boundsInRoot
        for (tag in listOf("dialer-key-1", "dialer-key-0", "dialer-key-#", "dialer-call", "dialer-backspace")) {
            val node = compose.onNodeWithTag(tag).assertIsDisplayed()
            assertInside(frame, node.fetchSemanticsNode().boundsInRoot)
        }
        capturePreview(screen, "feature-keypad-compact.png")
        compose.onNodeWithContentDescription("More number actions").performClick()
        compose.onNodeWithText("Message").performClick()
        compose.runOnIdle {
            assertEquals(1, messages)
            assertEquals(0, calls)
            assertEquals("+15551230001", number.value)
        }
        compose.onNodeWithTag("dialer-backspace").performClick()
        compose.runOnIdle { assertEquals("+1555123000", number.value) }
        compose.onNodeWithContentDescription("Show matching contacts").performClick()
        compose.onNodeWithContentDescription("Call Fixture contact 1, +15551230001").performClick()
        compose.runOnIdle {
            assertEquals(contacts.first(), calledMatch)
            assertEquals("+1555123000", number.value)
            assertEquals(0, calls)
        }
    }

    @Test
    fun choosingAndEditingNumberRequireExplicitActions_andNeverPlaceACall() {
        val number = mutableStateOf("1555")
        val results = mutableStateOf(contacts.take(2))
        var selected = 0
        var calledNumber: String? = null
        compose.setContent {
            KeypadFixtureTheme {
                Box(Modifier.fillMaxSize()) {
                    DialerKeypad(
                        number.value, { number.value = it }, { calledNumber = number.value }, "off",
                        matches = results.value,
                        onPickMatch = { selected++; number.value = it.number },
                        contactsAllowed = true, onAllowContacts = {},
                        accountLabel = "System default SIM", onChooseAccount = {},
                        onMessage = {}, onWhatsApp = {}, onTelegram = {},
                        onCallMatch = { calledNumber = it.number }, onSearchContacts = {},
                        modifier = Modifier.width(360.dp).height(580.dp),
                    )
                }
            }
        }
        compose.onNodeWithText("Fixture contact 1").assertIsDisplayed()
        compose.onNodeWithText("Fixture contact 2").assertDoesNotExist()
        compose.onNodeWithContentDescription("Show matching contacts").performClick()
        // A query update must not substitute a different row underneath a tap.
        compose.runOnIdle { results.value = contacts.drop(2) }
        compose.onNodeWithText("Fixture contact 1").assertIsDisplayed()
        compose.onNode(hasText("Fixture contact 3") and hasAnyAncestor(hasTestTag("dialer-match-picker"))).assertDoesNotExist()
        compose.onNodeWithText("Fixture contact 1").performClick()
        compose.runOnIdle {
            assertEquals(1, selected)
            assertEquals(contacts.first().number, number.value)
            assertEquals(null, calledNumber)
        }
        compose.onNodeWithText("Choose a number").assertDoesNotExist()
        compose.onNodeWithContentDescription("Edit phone number").performClick()
        compose.onNodeWithTag("dialer-number-editor").performTextReplacement("12N34")
        compose.onNodeWithTag("dialer-number-editor").assertTextContains("12N34")
        compose.onNodeWithText("Use number").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals("An invalid draft must not replace the saved recipient", contacts.first().number, number.value)
            assertEquals(null, calledNumber)
        }
        val editedNumber = "+१ (५५५) १२३-००९९"
        compose.onNodeWithTag("dialer-number-editor").performTextReplacement(editedNumber)
        compose.onNodeWithText("Use number").performClick()
        compose.runOnIdle {
            assertEquals(editedNumber, number.value)
            assertEquals(null, calledNumber)
        }
        compose.onNodeWithTag("dialer-call").performClick()
        compose.runOnIdle { assertEquals(editedNumber, calledNumber) }

        // An invalid suffix beyond the input limit must never disappear just
        // because a user presses another digit or holds zero for plus.
        val importedDraft = "1".repeat(100) + "N"
        compose.runOnIdle { number.value = importedDraft }
        compose.onNodeWithTag("dialer-key-5").performClick()
        compose.onNodeWithTag("dialer-key-0").performTouchInput { longClick() }
        compose.onNodeWithTag("dialer-call").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(importedDraft, number.value)
            assertEquals(editedNumber, calledNumber)
        }
    }

    @Test
    fun liveT9PreviewCallsTheShownContact_onlyAfterItsPhoneButtonIsPressed() {
        val number = mutableStateOf("72")
        val saved = listOf(
            ContactEntry(11, "Sandeep Fixture", "+15551230011", null),
            ContactEntry(12, "Saurabh Fixture", "+15551230012", null),
        )
        val calls = mutableListOf<ContactEntry>()
        var typedNumberCalls = 0
        var picks = 0
        var nameSearches = 0
        compose.setContent {
            KeypadFixtureTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    DialerKeypad(
                        number.value, { number.value = it }, { typedNumberCalls++ }, "off",
                        matches = dialerContactMatches(saved, number.value),
                        onPickMatch = { picks++; number.value = it.number },
                        contactsAllowed = true, onAllowContacts = {},
                        accountLabel = "System default SIM", onChooseAccount = {},
                        onMessage = {}, onWhatsApp = {}, onTelegram = {},
                        onCallMatch = { calls += it }, onSearchContacts = { nameSearches++ },
                        modifier = Modifier.width(360.dp).height(580.dp),
                    )
                }
            }
        }
        compose.onNodeWithText("Sandeep Fixture").assertIsDisplayed()
        val key = compose.onNodeWithTag("dialer-key-8").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("dialer-key-8").performClick()
        compose.onNodeWithText("Saurabh Fixture").assertIsDisplayed()
        compose.onNodeWithText("Sandeep Fixture").assertDoesNotExist()
        assertSameBounds(key, compose.onNodeWithTag("dialer-key-8").fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle {
            assertEquals("728", number.value)
            assertTrue(calls.isEmpty())
            assertEquals(0, typedNumberCalls)
            assertEquals(0, picks)
        }
        compose.onNodeWithTag("dialer-match-call").performClick()
        compose.runOnIdle {
            assertEquals(listOf(saved[1]), calls)
            assertEquals("728", number.value)
            assertEquals(0, typedNumberCalls)
            assertEquals(0, picks)
        }
        compose.onNodeWithContentDescription("Search contacts by name").performClick()
        compose.runOnIdle { assertEquals(1, nameSearches); assertEquals("728", number.value) }
        compose.onNodeWithText("Saurabh Fixture").performClick()
        compose.runOnIdle {
            assertEquals(saved[1].number, number.value)
            assertEquals(1, picks)
            assertEquals(listOf(saved[1]), calls)
            assertEquals(0, typedNumberCalls)
        }
    }

    @Composable
    private fun KeypadFixtureTheme(content: @Composable () -> Unit) {
        SCallerTheme("emerald") {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                content = content,
            )
        }
    }

    private fun assertSameBounds(expected: Rect, actual: Rect) {
        assertEquals("Key left edge moved", expected.left, actual.left, 1f)
        assertEquals("Key top edge moved", expected.top, actual.top, 1f)
        assertEquals("Key width changed", expected.width, actual.width, 1f)
        assertEquals("Key height changed", expected.height, actual.height, 1f)
    }

    private fun assertInside(frame: Rect, control: Rect) {
        assertTrue("Control should have a nonzero touch area", control.width > 0 && control.height > 0)
        assertTrue("Control must remain inside the available screen", control.left >= frame.left - 1 && control.top >= frame.top - 1 && control.right <= frame.right + 1 && control.bottom <= frame.bottom + 1)
    }
}
