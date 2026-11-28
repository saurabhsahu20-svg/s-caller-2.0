package com.scaller.premium.data

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.testutil.PreferenceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeypadFeedbackPreferencesTest {
    @Test
    fun existingInstallationGetsDefault_andChoicePersistsWithoutChangingOtherOptions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PreferenceSnapshot(context).use {
            val stored = context.getSharedPreferences("premium_preferences", Context.MODE_PRIVATE)
            assertTrue(stored.edit().remove(AppPreferences.KEYPAD_HAPTICS).commit())
            val preferences = AppPreferences(context)
            val before = preferences.snapshot()
            assertTrue("An installation without the new key gets the documented default", before.keypadHaptics)

            preferences.keypadHaptics = false
            assertEquals(before.copy(keypadHaptics = false), AppPreferences(context).snapshot())
            assertTrue("An earlier settings snapshot remains immutable", before.keypadHaptics)

            preferences.keypadHaptics = true
            assertEquals(before, AppPreferences(context).snapshot())
        }
    }
}
