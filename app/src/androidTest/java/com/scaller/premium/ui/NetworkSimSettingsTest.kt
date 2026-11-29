package com.scaller.premium.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.data.NetworkSimDefaults
import com.scaller.premium.data.NetworkSimReadState
import com.scaller.premium.data.SystemSimProfile
import com.scaller.premium.testutil.captureDisplayPreview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkSimSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun smsAndDataShowTheirOwnDefaults_andOpenOnlyTheChosenSettingsAction() {
        val calls = mutableListOf<String>()
        val defaults = NetworkSimDefaults(NetworkSimReadState.AVAILABLE,
            listOf(SystemSimProfile(4, 0, "Carrier A"), SystemSimProfile(27, 1, "Carrier B")), 27, 4)
        compose.setContent { SCallerTheme("emerald") {
            NetworkSimSettingsCard(defaults, { calls += "sms" }, { calls += "data" }, { calls += "permission" })
        } }
        compose.onNodeWithText("Carrier B · SIM 2").assertIsDisplayed()
        compose.onNodeWithText("Carrier A · SIM 1").assertIsDisplayed()
        captureDisplayPreview("feature-sms-data-sim-settings.png")
        compose.onNodeWithTag("settings-sms-sim").performClick()
        compose.onNodeWithTag("settings-data-sim").performClick()
        compose.runOnIdle { assertEquals(listOf("sms", "data"), calls) }
    }

    @Test fun missingPermissionKeepsBothSettingsActionsAvailable_withoutChoosingASim() {
        val calls = mutableListOf<String>()
        compose.setContent { SCallerTheme("emerald") {
            NetworkSimSettingsCard(NetworkSimDefaults(NetworkSimReadState.PERMISSION_REQUIRED),
                { calls += "sms" }, { calls += "data" }, { calls += "permission" })
        } }
        compose.onNodeWithText("No active SIM").assertDoesNotExist()
        compose.onNodeWithTag("settings-sms-sim").assertIsDisplayed().performClick()
        compose.onNodeWithTag("settings-data-sim").assertIsDisplayed().performClick()
        compose.onNodeWithTag("settings-network-sim-permission").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("sms", "data", "permission"), calls) }
    }
}
