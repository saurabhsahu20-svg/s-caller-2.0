package com.scaller.premium.setup

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkSettingsIntentTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun simSettingsUsesPublicFallbacksWithoutChangingAnySubscription() {
        val attempts = mutableListOf<Intent>()
        val fake = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) {
                attempts += Intent(intent)
                if (attempts.size == 1) throw ActivityNotFoundException()
                if (attempts.size == 2) throw SecurityException("Managed settings destination")
            }
        }
        assertTrue(openSimNetworkSettings(fake).isSuccess)
        assertEquals(listOf(Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_NETWORK_OPERATOR_SETTINGS, Settings.ACTION_SETTINGS),
            attempts.map { it.action })
        assertTrue(attempts.all { it.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0 && it.data == null && it.extras == null })
    }

    @Test fun unavailableSystemSettingsReturnsAnErrorInsteadOfReportingASimChange() {
        val fake = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) { throw ActivityNotFoundException() }
        }
        assertTrue(openSimNetworkSettings(fake).isFailure)
    }

    @Test fun messageToneSettingsTargetsTheActualMessagesPackageAndNeverComposesOrSends() {
        val packageName = "com.example.messages"
        val intents = messageAppSettingsIntents(packageName)
        assertEquals(2, intents.size)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intents[0].action)
        assertEquals(packageName, intents[0].getStringExtra(Settings.EXTRA_APP_PACKAGE))
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intents[1].action)
        assertEquals("package:" + packageName, intents[1].data.toString())
        assertTrue(intents.none { it.action == Intent.ACTION_SENDTO || it.action == Intent.ACTION_SEND })
    }
}
