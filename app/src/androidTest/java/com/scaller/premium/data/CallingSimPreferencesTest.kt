package com.scaller.premium.data

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.testutil.PreferenceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallingSimPreferencesTest {
    @Test fun savedSimSurvivesNewOwnerAndChangingModeRemovesOldIdentity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PreferenceSnapshot(context).use {
            val preferences = AppPreferences(context)
            val saved = CallingSimPreference.saved(callingAccountKey("synthetic/.Calls", "fixture-sim", 0), "Test carrier")
            preferences.callingSim = saved
            val oldSnapshot = preferences.snapshot()
            assertEquals(saved, AppPreferences(context).snapshot().callingSim)

            preferences.callingSim = CallingSimPreference(CallingSimMode.ASK)
            assertEquals(CallingSimPreference(CallingSimMode.ASK), AppPreferences(context).callingSim)
            assertEquals(saved, oldSnapshot.callingSim)
            val storage = context.getSharedPreferences("premium_preferences", Context.MODE_PRIVATE)
            assertNull(storage.getString("calling_sim_key", null))
            assertNull(storage.getString("calling_sim_label", null))

            preferences.callingSim = CallingSimPreference()
            assertEquals(CallingSimPreference(), AppPreferences(context).callingSim)
        }
    }

    @Test fun missingSettingsUseSystemDefaultButDamagedSavedIdentityDoesNotFallBack() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PreferenceSnapshot(context).use {
            val storage = context.getSharedPreferences("premium_preferences", Context.MODE_PRIVATE)
            assertTrue(storage.edit().remove("calling_sim_mode").remove("calling_sim_key").remove("calling_sim_label").commit())
            assertEquals(CallingSimPreference(), AppPreferences(context).callingSim)

            assertTrue(storage.edit().putString("calling_sim_mode", "SAVED").commit())
            assertEquals(CallingSimDecision.SavedUnavailable,
                resolveCallingSim(AppPreferences(context).callingSim, listOf("another-sim"), true))
            assertTrue(storage.edit().putString("calling_sim_mode", "unrecognized-mode").commit())
            assertEquals(CallingSimMode.ASK, AppPreferences(context).callingSim.mode)
        }
    }
}
