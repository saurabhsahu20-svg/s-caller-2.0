package com.scaller.premium.ui

import android.content.ComponentName
import android.os.Process
import android.telecom.PhoneAccountHandle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.data.AppPreferences
import com.scaller.premium.data.CallingSimMode
import com.scaller.premium.data.CallingSimPreference
import com.scaller.premium.data.callingAccountKey
import com.scaller.premium.telecom.DialerAccount
import com.scaller.premium.testutil.PreferenceSnapshot
import com.scaller.premium.testutil.captureDisplayPreview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallingSimSettingsTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun account(id: String, detail: String) = DialerAccount(
        PhoneAccountHandle(ComponentName(context, "SyntheticCalls"), id, Process.myUserHandle()),
        "Test carrier", callingAccountKey("synthetic/.Calls", id, 0), detail,
    )

    @Test fun physicalSelectionSavesTheExactSimAndModesRemainSeparate() {
        PreferenceSnapshot(context).use {
            val preferences = AppPreferences(context)
            preferences.callingSim = CallingSimPreference()
            val selected = mutableStateOf(preferences.callingSim)
            val first = account("first", "SIM 1")
            val second = account("second", "SIM 2")
            compose.setContent {
                SCallerTheme("emerald") {
                    CallingSimPreferenceSheet(selected.value, listOf(first, second), true, {}, {
                        preferences.callingSim = it
                        selected.value = it
                    }, {})
                }
            }
            compose.onNodeWithTag("sim-choice-system").assertIsSelected()
            compose.onNodeWithTag("sim-choice-account-${second.key}").assertIsDisplayed().performTouchInput { click(center) }
            compose.onNodeWithTag("sim-choice-account-${second.key}").assertIsSelected()
            compose.runOnIdle { assertEquals(second.key, AppPreferences(context).callingSim.accountKey) }
            captureDisplayPreview("feature-calling-sim-picker.png")
            compose.onNodeWithTag("sim-choice-ask").performTouchInput { click(center) }.assertIsSelected()
            compose.runOnIdle { assertEquals(CallingSimPreference(CallingSimMode.ASK), AppPreferences(context).callingSim) }
            compose.onNodeWithTag("sim-choice-system").performClick().assertIsSelected()
            compose.runOnIdle { assertEquals(CallingSimPreference(), AppPreferences(context).callingSim) }
        }
    }

    @Test fun permissionStateDoesNotShowAFakeNoSimResult() {
        var requests = 0
        compose.setContent {
            SCallerTheme("emerald") {
                CallingSimPreferenceSheet(CallingSimPreference(), emptyList(), false, { requests++ }, {}, {})
            }
        }
        compose.onNodeWithText("Allow SIM access").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, requests) }
        compose.onNodeWithText("No calling SIM is currently available. Check that a SIM is enabled in your phone's settings.").assertDoesNotExist()
    }

    @Test fun missingSavedSimStaysExplicitUntilUserChoosesAnotherMode() {
        val missing = CallingSimPreference.saved("removed-account", "Removed carrier")
        var changes = 0
        compose.setContent {
            SCallerTheme("emerald") {
                CallingSimPreferenceSheet(missing, listOf(account("remaining", "SIM 2")), true, {}, { changes++ }, {})
            }
        }
        compose.onNodeWithText("Your saved SIM is unavailable. Choose another SIM or System default before calling.").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, changes) }
    }
}
