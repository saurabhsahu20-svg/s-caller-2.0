package com.scaller.premium.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Only disposable preview preferences are modified; never Contacts or real phone calls. */
@RunWith(AndroidJUnit4::class)
class CallerPosterOptionsTest {
    @Test fun optionsApplyToAllNumbersOfOneContact_andCanReturnToGlobalSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.scaller.premium.preview", context.packageName)
        val store = CallerPosterStore(context)
        val numbers = listOf("+918085808586", "+919876543210")
        try {
            val chosen = CallerPosterOptions(depthEnabled = true, focus = "center", strength = "strong")
            assertTrue(store.setOptions(numbers, chosen))
            numbers.forEach { number -> assertEquals(chosen, store.options(number)) }
            val softer = chosen.copy(strength = "subtle", depthEnabled = false)
            assertTrue(store.setOptions(numbers, softer))
            numbers.forEach { number -> assertEquals(softer, store.options(number)) }
            assertFalse(store.setOptions(listOf("private"), chosen))
        } finally {
            assertTrue(store.setOptions(numbers, CallerPosterOptions()))
        }
        numbers.forEach { number -> assertEquals(CallerPosterOptions(), store.options(number)) }
    }
}
