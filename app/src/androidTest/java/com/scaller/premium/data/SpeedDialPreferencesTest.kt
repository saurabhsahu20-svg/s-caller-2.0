package com.scaller.premium.data

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.testutil.PreferenceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpeedDialPreferencesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun exactSlotsPersistAcrossOwnersAndRejectedReplacementPreservesPreviousRecipient() {
        PreferenceSnapshot(context).use {
            val preferences = SpeedDialPreferences(context)
            SPEED_DIAL_SLOTS.forEach { preferences.set(it, null) }
            val second = SpeedDialEntry("Home", "+12025550102")
            val ninth = SpeedDialEntry("Desk", "0012025550109")
            preferences.set(2, second)
            preferences.set(9, ninth)
            val snapshot = preferences.load()
            assertEquals(mapOf(2 to second, 9 to ninth), SpeedDialPreferences(context).load())
            assertThrows(IllegalArgumentException::class.java) { preferences.set(2, SpeedDialEntry("Wrong", "555;123")) }
            assertEquals(second, SpeedDialPreferences(context).load()[2])
            preferences.set(2, SpeedDialEntry("New name", "+12025550122"))
            assertEquals(ninth, SpeedDialPreferences(context).load()[9])
            preferences.set(2, null)
            assertEquals(mapOf(9 to ninth), SpeedDialPreferences(context).load())
            assertEquals(second, snapshot[2])
        }
    }

    @Test fun malformedStoredValuesAndKeysOutsideTwoToNineCannotBecomeShortcuts() {
        PreferenceSnapshot(context).use {
            val preferences = SpeedDialPreferences(context)
            SPEED_DIAL_SLOTS.forEach { preferences.set(it, null) }
            val storage = context.getSharedPreferences("premium_preferences", Context.MODE_PRIVATE)
            assertTrue(storage.edit()
                .putString("${SPEED_DIAL_KEY_PREFIX}1", encodeSpeedDialEntry(SpeedDialEntry("Reserved", "123")))
                .putString("${SPEED_DIAL_KEY_PREFIX}2", "v1:4:Home6:12 345")
                .putInt("${SPEED_DIAL_KEY_PREFIX}3", 12345)
                .putString("${SPEED_DIAL_KEY_PREFIX}4", "v2:4:Home3:123")
                .commit())
            assertTrue(preferences.load().isEmpty())
            for (slot in listOf(0, 1, 10)) assertThrows(IllegalArgumentException::class.java) {
                preferences.set(slot, SpeedDialEntry("Invalid key", "123"))
            }
            preferences.set(8, SpeedDialEntry("Valid key", "123"))
            assertFalse(preferences.load().containsKey(1))
            assertEquals(SpeedDialEntry("Valid key", "123"), preferences.load()[8])
        }
    }
}
