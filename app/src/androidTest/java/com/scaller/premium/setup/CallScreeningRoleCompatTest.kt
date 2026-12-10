package com.scaller.premium.setup

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallScreeningRoleCompatTest {
    @Test fun legacyAndroidDoesNotLoadMissingRoleManagerClass() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        if (Build.VERSION.SDK_INT < 29) {
            assertFalse(CallScreeningRoleAccess.isAvailable(context))
            assertFalse(CallScreeningRoleAccess.isGranted(context))
            assertFalse(CallScreeningRoleAccess.requestIntent(context) != null)
        } else {
            // Modern systems may legitimately make the role unavailable in an emulator.
            CallScreeningRoleAccess.isAvailable(context)
            CallScreeningRoleAccess.isGranted(context)
        }
    }
}
