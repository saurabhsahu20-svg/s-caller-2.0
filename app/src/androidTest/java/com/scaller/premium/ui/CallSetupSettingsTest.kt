package com.scaller.premium.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.data.AppPreferences
import com.scaller.premium.setup.AudioCapabilities
import com.scaller.premium.setup.DeviceAccess
import com.scaller.premium.testutil.PreferenceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallSetupSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun incompleteSetupExposesEveryActionOnce_andReadyStateKeepsControlsAvailable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PreferenceSnapshot(context).use {
            val preferences = AppPreferences(context)
            val access = mutableStateOf(DeviceAccess(false, false, false, false, false, false, false))
            val requests = mutableListOf<String>()
            compose.setContent {
                SCallerTheme("emerald") {
                    SettingsScreen(
                        access = access.value, settings = preferences.snapshot(), preferences = preferences,
                        audio = AudioCapabilities(false, false, false, false, false),
                        onRole = { requests += "role" },
                        onCallPermission = { requests += "calling" },
                        onContacts = {}, onHistory = {},
                        onNotifications = { requests += "notifications" },
                        onFullScreen = { requests += "fullscreen" },
                        onIncomingChannel = { requests += "incoming" },
                        onAppSettings = {}, onSimNetwork = {}, onHistoryChanges = {},
                    )
                }
            }

            compose.onNodeWithText("Finish call setup").assertIsDisplayed()
            compose.onNodeWithText("Review incoming call alerts").assertIsDisplayed()
            compose.onNodeWithText("Default phone app").assertDoesNotExist()
            compose.onNodeWithTag("settings-call-setup").performClick()
            val actions = listOf("Default phone app", "Call notifications", "Incoming call alerts", "Full-screen incoming calls", "Calling permission")
            for (label in actions) {
                compose.onAllNodesWithText(label).assertCountEquals(1)
                compose.onNodeWithText(label).performScrollTo().assertIsEnabled().performClick()
            }
            compose.runOnIdle {
                assertEquals(listOf("role", "notifications", "incoming", "fullscreen", "calling"), requests)
                access.value = DeviceAccess(true, true, false, false, true, true, true)
            }
            compose.onNodeWithText("Call setup complete").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Incoming call alerts").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(2, requests.count { it == "incoming" }) }
            compose.onNodeWithTag("settings-call-setup").performScrollTo().performClick()
            for (label in actions) compose.onNodeWithText(label).assertDoesNotExist()
            compose.runOnIdle { assertEquals(6, requests.size) }
        }
    }
}
