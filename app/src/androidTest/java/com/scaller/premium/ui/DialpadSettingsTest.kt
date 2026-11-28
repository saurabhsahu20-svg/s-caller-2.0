package com.scaller.premium.ui

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.data.AppPreferences
import com.scaller.premium.setup.AudioCapabilities
import com.scaller.premium.setup.DeviceAccess
import com.scaller.premium.testutil.PreferenceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DialpadSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun dialpadOptionsDispatchIndependently_andHapticChoiceUpdatesImmediately() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PreferenceSnapshot(context).use {
            val preferences = AppPreferences(context)
            preferences.keypadHaptics = true
            var speedDialRequests = 0
            var carrierRequests = 0
            compose.setContent {
                val settings = remember { mutableStateOf(preferences.snapshot()) }
                DisposableEffect(preferences) {
                    val observation = preferences.observe { settings.value = preferences.snapshot() }
                    onDispose { observation.close() }
                }
                SCallerTheme("emerald") {
                    SettingsScreen(
                        access = DeviceAccess(true, true, true, true, true, true, true, true),
                        settings = settings.value,
                        preferences = preferences,
                        audio = AudioCapabilities(true, true, true, true, true),
                        onRole = {}, onCallPermission = {}, onContacts = {}, onHistory = {},
                        onNotifications = {}, onFullScreen = {}, onIncomingChannel = {},
                        onAppSettings = {}, onSimNetwork = {}, onHistoryChanges = {},
                        onManageSpeedDial = { speedDialRequests++ }, speedDialCount = 3,
                        onCarrierSettings = { carrierRequests++ },
                    )
                }
            }

            compose.onNodeWithText("Call recording").assertDoesNotExist()
            compose.onNodeWithText("CALL RECORDING").assertDoesNotExist()
            compose.onNodeWithText("Speed dial").performScrollTo().assertIsDisplayed().performClick()
            compose.runOnIdle {
                assertEquals(1, speedDialRequests)
                assertEquals(0, carrierRequests)
            }
            compose.onNodeWithText("Haptic feedback").performScrollTo().assertIsOn().performClick().assertIsOff()
            compose.runOnIdle { assertFalse(AppPreferences(context).snapshot().keypadHaptics) }

            compose.onNodeWithText("Call waiting & carrier settings").performScrollTo().performClick()
            compose.runOnIdle {
                assertEquals(1, speedDialRequests)
                assertEquals(1, carrierRequests)
            }
        }
    }
}
