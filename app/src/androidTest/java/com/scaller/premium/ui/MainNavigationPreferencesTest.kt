package com.scaller.premium.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.MainActivity
import com.scaller.premium.data.AppPreferences
import com.scaller.premium.data.CallingSimMode
import com.scaller.premium.data.CallingSimPreference
import com.scaller.premium.testutil.PreferenceSnapshot
import com.scaller.premium.testutil.capturePreview
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainNavigationPreferencesTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var original: PreferenceSnapshot
    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Before
    fun establishPreferenceFixture() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        original = PreferenceSnapshot(context)
        AppPreferences(context).keypadHand = "off"
        AppPreferences(context).callingSim = CallingSimPreference()
        compose.activityRule.scenario.recreate()
    }

    @After
    fun restoreExactPreferences() {
        if (::original.isInitialized) original.close()
    }

    private fun tab(label: String) = compose.onNode(tabRole and hasText(label))

    @Test
    fun callSetupLivesInSettings_andRecentsStaysClearAfterReturning() {
        tab("Recents").performClick()
        compose.onNodeWithText("Recent calls").assertIsDisplayed()
        compose.onNodeWithTag("settings-call-setup").assertDoesNotExist()
        compose.onNodeWithText("Finish call setup").assertDoesNotExist()
        compose.onNodeWithText("Review incoming call alerts").assertDoesNotExist()
        capturePreview(compose.onRoot(), "feature-recents-clean.png")

        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithTag("settings-call-setup").assertIsDisplayed().performClick()
        for (label in listOf("Default phone app", "Call notifications", "Incoming call alerts", "Full-screen incoming calls", "Calling permission")) {
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Incoming call alerts").performScrollTo()
        capturePreview(compose.onRoot(), "feature-settings-call-setup.png")

        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Default phone app").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Back to calls").performClick()
        compose.onNodeWithText("Recent calls").assertIsDisplayed()
        compose.onNodeWithTag("settings-call-setup").assertDoesNotExist()
        compose.onNodeWithText("Review incoming call alerts").assertDoesNotExist()
    }

    @Test
    fun callingSimChoiceFromSettings_persistsAndUpdatesActualKeypad() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithTag("calling-sim-settings").performScrollTo().performClick()
        compose.onNodeWithTag("sim-choice-ask").performClick()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.runOnIdle { assertEquals(CallingSimMode.ASK, AppPreferences(context).callingSim.mode) }
        compose.onNodeWithContentDescription("Back to calls").performClick()
        tab("Keypad").performClick()
        compose.onNodeWithText("Ask every time").assertIsDisplayed()

        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Ask every time").assertIsDisplayed()
        compose.onNodeWithText("Ask every time").performClick()
        compose.onNodeWithTag("sim-choice-ask").assertIsSelected()
        compose.onNodeWithTag("sim-choice-system").performClick()
        compose.onNodeWithText("System default SIM").assertIsDisplayed()
        compose.runOnIdle { assertEquals(CallingSimMode.SYSTEM, AppPreferences(context).callingSim.mode) }
    }

    @Test
    fun favoritesAndSettingsNavigation_work_andOneHandChoicePersistsAcrossRecreation() {
        compose.onAllNodes(tabRole).assertCountEquals(4)
        for (label in listOf("Recents", "Contacts", "Keypad", "Favorites")) {
            tab(label).assertIsDisplayed().performClick().assertIsSelected()
        }
        capturePreview(compose.onRoot(), "feature-main-favorites.png")

        compose.onNodeWithContentDescription("Settings").assertIsDisplayed().performClick()
        compose.onNodeWithText("Your phone. Your way.").assertIsDisplayed()
        capturePreview(compose.onRoot(), "feature-settings.png")
        compose.onNodeWithText("Left").performScrollTo().performClick().assertIsSelected()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.runOnIdle { assertEquals("left", AppPreferences(context).snapshot().keypadHand) }
        compose.onNodeWithContentDescription("Back to calls").performClick()
        tab("Keypad").performClick().assertIsSelected()
        val leftKeyPosition = compose.onNodeWithText("1").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.x
        capturePreview(compose.onRoot(), "feature-keypad-left.png")

        compose.activityRule.scenario.recreate()
        tab("Keypad").performClick().assertIsSelected()
        val restoredKeyPosition = compose.onNodeWithText("1").fetchSemanticsNode().boundsInRoot.center.x
        assertEquals("The actual keypad remains left aligned after Activity recreation", leftKeyPosition, restoredKeyPosition, 1f)
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Left").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Right").performScrollTo().performClick().assertIsSelected()
        compose.runOnIdle { assertEquals("right", AppPreferences(context).snapshot().keypadHand) }
        compose.onNodeWithContentDescription("Back to calls").performClick()
        tab("Keypad").performClick()
        val rightKeyPosition = compose.onNodeWithText("1").fetchSemanticsNode().boundsInRoot.center.x
        assertTrue("The preference moves the actual keypad toward the selected physical hand", rightKeyPosition > leftKeyPosition + 2f)
        capturePreview(compose.onRoot(), "feature-keypad-right.png")
    }
}
