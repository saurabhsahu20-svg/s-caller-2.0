package com.scaller.premium.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.testutil.PreferenceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FavoritePreferencesTest {
    @Test
    fun favoritesSurviveNewPreferenceOwner_andTogglingOneKeepsTheOthers() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PreferenceSnapshot(context).use {
            val preferences = AppPreferences(context)
            val first = 900000001L
            val second = 900000002L
            listOf(first, second).filter { it in preferences.favoriteContactIds }.forEach(preferences::toggleFavorite)
            val baseline = preferences.snapshot()

            preferences.toggleFavorite(first)
            assertTrue(first in AppPreferences(context).snapshot().favoriteContactIds)
            preferences.toggleFavorite(second)
            preferences.toggleFavorite(first)
            val restored = AppPreferences(context).snapshot().favoriteContactIds
            assertFalse(first in restored)
            assertTrue(second in restored)
            assertEquals(baseline.favoriteContactIds + second, restored)
            assertFalse("An earlier snapshot must not be mutated by later toggles", second in baseline.favoriteContactIds)
        }
    }
}
