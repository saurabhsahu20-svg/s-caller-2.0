package com.scaller.premium.ui

import android.os.SystemClock
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.data.SpeedDialEntry
import com.scaller.premium.testutil.captureDisplayPreview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpeedDialSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun contactSelectionUsesExactNumberAndRequiresSaveBeforeChangingSlot() {
        val first = ContactEntry(2401, "Fixture person", "+12025550201", null)
        val second = ContactEntry(2401, "Fixture person", "+12025550202", null)
        val original = SpeedDialEntry("Home", "+12025550102")
        val other = SpeedDialEntry("Work", "+12025550109")
        val assignments = mutableStateOf(mapOf(2 to original, 9 to other))
        var saves = 0
        compose.setContent {
            SCallerTheme("emerald") {
                SpeedDialSettingsSheet(assignments.value, listOf(first, second), true, {}, { slot, entry ->
                    saves++
                    assignments.value = if (entry == null) assignments.value - slot else assignments.value + (slot to entry)
                }, {})
            }
        }
        compose.onNodeWithTag("speed-dial-slot-2").assertIsDisplayed().performTouchInput { click(center) }
        compose.onNodeWithTag("speed-dial-choose-contact").performScrollTo().performClick()
        compose.onNodeWithTag("speed-dial-contact-query").performTextInput("fixture")
        compose.onNodeWithTag("speed-dial-contact:${second.id}:${second.number}").performClick()
        compose.runOnIdle { assertEquals(0, saves); assertEquals(original, assignments.value[2]) }
        compose.onNodeWithTag("speed-dial-save").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(SpeedDialEntry(second.name, second.number), assignments.value[2]); assertEquals(other, assignments.value[9]) }
        compose.onNodeWithTag("speed-dial-slot-2").assertIsDisplayed()
        captureDisplayPreview("feature-speed-dial.png")
        compose.onNodeWithTag("speed-dial-slot-2").performClick()
        compose.onNodeWithTag("speed-dial-remove").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(mapOf(9 to other), assignments.value); assertEquals(2, saves) }
    }

    @Test fun manualEntryWorksWithoutContactsAndInvalidDraftCannotBeSaved() {
        var permissions = 0
        val saved = mutableListOf<Pair<Int, SpeedDialEntry?>>()
        compose.setContent {
            SCallerTheme("emerald") {
                SpeedDialSettingsSheet(emptyMap(), emptyList(), false, { permissions++ }, { slot, entry -> saved += slot to entry }, {}, initialSlot = 7)
            }
        }
        compose.onNodeWithTag("speed-dial-save").assertIsNotEnabled()
        clickAfterSheetSettles("speed-dial-choose-contact")
        compose.runOnIdle { assertEquals(1, permissions); assertEquals(0, saved.size) }
        compose.onNodeWithTag("speed-dial-name").performTextInput("Home")
        compose.onNodeWithTag("speed-dial-number").performTextInput("555;123")
        compose.onNodeWithTag("speed-dial-save").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("speed-dial-number").performScrollTo().performTextReplacement("+91 (00) 1234-5678")
        compose.onNodeWithTag("speed-dial-save").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(7 to SpeedDialEntry("Home", "+910012345678")), saved) }
    }

    @Test fun failedSaveKeepsBothFieldsAndDoneRetriesTheExactDraft() {
        val name = "अनन्या Sahu"
        val number = "+919876543210"
        var attempts = 0
        val stored = mutableListOf<SpeedDialEntry?>()
        compose.setContent {
            SCallerTheme("emerald") {
                SpeedDialSettingsSheet(emptyMap(), emptyList(), false, {}, { _, entry ->
                    attempts++
                    if (attempts == 1) throw java.io.IOException("test storage failure")
                    stored += entry
                }, {}, initialSlot = 2)
            }
        }
        val nameField = compose.onNodeWithTag("speed-dial-name")
        val phoneField = compose.onNodeWithTag("speed-dial-number")
        nameField.performTextInput(name)
        nameField.performImeAction()
        phoneField.performTextInput(number)
        compose.onNodeWithTag("speed-dial-save").performScrollTo().performClick()
        compose.onNodeWithText("Could not save this speed dial. Please try again.").assertExists()
        nameField.assertTextContains(name)
        phoneField.assertTextContains(number)
        phoneField.performScrollTo().performClick().performImeAction()
        compose.runOnIdle { assertEquals(listOf(SpeedDialEntry(name, number)), stored) }
        compose.onNodeWithTag("speed-dial-slot-2").assertExists()
    }

    private fun clickAfterSheetSettles(tag: String) {
        val button = compose.onNodeWithTag(tag)
        button.performScrollTo()
        // Compose's click injects real touch input. A newly opened Android dialog can
        // still be receiving window/inset events after its composition is idle.
        // Wait for the displayed target to settle, then send exactly one tap.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        instrumentation.uiAutomation.waitForIdle(150L, 3_000L)
        var previous: Rect? = null
        var stableSince = 0L
        compose.waitUntil(timeoutMillis = 5_000L) {
            val bounds = runCatching {
                button.assertIsDisplayed().assertIsEnabled().fetchSemanticsNode().boundsInRoot
            }.getOrNull()
            val now = SystemClock.uptimeMillis()
            if (bounds == null || bounds.width <= 0f || bounds.height <= 0f || bounds != previous) {
                previous = bounds
                stableSince = now
                false
            } else now - stableSince >= 200L
        }
        button.assertIsDisplayed().assertIsEnabled().performTouchInput { click(center) }
    }
}
