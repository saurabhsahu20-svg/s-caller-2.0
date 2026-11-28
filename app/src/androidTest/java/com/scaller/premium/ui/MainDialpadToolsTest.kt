package com.scaller.premium.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.MainActivity
import com.scaller.premium.data.AppPreferences
import com.scaller.premium.data.SpeedDialEntry
import com.scaller.premium.data.SpeedDialPreferences
import com.scaller.premium.testutil.PreferenceSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainDialpadToolsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var original: PreferenceSnapshot
    private var oldClip: ClipData? = null
    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Before fun prepareFixture() {
        original = PreferenceSnapshot(context)
        AppPreferences(context).keypadHand = "off"
        for (slot in 2..9) SpeedDialPreferences(context).set(slot, null)
        compose.activityRule.scenario.recreate()
        compose.runOnIdle { oldClip = context.getSystemService(ClipboardManager::class.java).primaryClip }
    }

    @After fun restoreFixture() {
        try {
            compose.runOnIdle {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                val before = oldClip
                if (before != null) clipboard.setPrimaryClip(before)
                else if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip()
                else clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        } finally {
            if (::original.isInitialized) original.close()
        }
    }

    private fun openKeypad() = compose.onNode(tabRole and hasText("Keypad")).performClick()
    private fun openTools() = compose.onNodeWithContentDescription("More number actions").performClick()
    private fun menuAction(label: String) = compose.onNode(
        hasText(label) and hasAnyAncestor(hasTestTag("dialer-number-actions")),
    )

    @Test fun explicitPasteFillsTheExactDraft_andInvalidClipboardDoesNotReplaceIt() {
        openKeypad()
        val number = "+१ (५५५) १२३-०००७"
        compose.runOnIdle { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Fixture number", number)) }
        openTools()
        menuAction("Paste number").performScrollTo().performClick()
        compose.onNodeWithTag("dialer-number").assertTextContains(number)
        compose.onNodeWithTag("dialer-call").assertIsDisplayed().assertIsEnabled()
        compose.runOnIdle { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Invalid fixture", "123\n456")) }
        openTools()
        menuAction("Paste number").performScrollTo().performClick()
        compose.onNodeWithTag("dialer-number").assertTextContains(number)
        compose.runOnIdle { assertTrue(com.scaller.premium.telecom.CallController.state.value.calls.isEmpty()) }
    }

    @Test fun speedDialAssignmentThroughActualApp_persistsAndCanBeRemovedWithoutCalling() {
        openKeypad()
        openTools()
        menuAction("Speed dial").performScrollTo().performClick()
        compose.onNodeWithTag("speed-dial-slot-2").performClick()
        compose.onNodeWithTag("speed-dial-name").performTextReplacement("Fixture quick call")
        compose.onNodeWithTag("speed-dial-number").performTextReplacement("+15551230007")
        closeSoftKeyboard()
        compose.onNodeWithTag("speed-dial-save").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(SpeedDialEntry("Fixture quick call", "+15551230007"), SpeedDialPreferences(context).load()[2]) }
        compose.onNodeWithContentDescription("Close speed dial").performClick()
        compose.activityRule.scenario.recreate()
        openTools()
        menuAction("Speed dial").performScrollTo().performClick()
        compose.onNodeWithTag("speed-dial-slot-2").assertIsDisplayed().assertTextContains("Fixture quick call")
        compose.onNodeWithTag("speed-dial-slot-2").performClick()
        compose.onNodeWithTag("speed-dial-remove").performScrollTo().performClick()
        compose.runOnIdle {
            assertTrue(SpeedDialPreferences(context).load().isEmpty())
            assertTrue(com.scaller.premium.telecom.CallController.state.value.calls.isEmpty())
        }
    }
}
