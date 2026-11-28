package com.scaller.premium.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.telecom.TelecomManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.MainActivity
import com.scaller.premium.telecom.CallController
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Android intent delivery, with no Call-button taps or permission/role changes. */
@RunWith(AndroidJUnit4::class)
class MainActivityDialIntentTest {
    // No Activity is launched until the disposable-emulator guards have passed.
    @get:Rule val compose = createEmptyComposeRule()
    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Test fun actionDialOnlyFillsKeypad_andEditedDigitsSurviveActivityRecreation() {
        val initial = "+12025550182"
        val edited = "+12025550183"
        withDialScenario(initial) { scenario, observedCall ->
            assertKeypadNumber(initial)
            compose.onNodeWithTag("dialer-backspace").performClick()
            compose.onNodeWithTag("dialer-key-3").performClick()
            assertKeypadNumber(edited)

            // Recreating must restore the edited state, not replay the original
            // ACTION_DIAL URI still attached to the Activity's launch Intent.
            scenario.recreate()
            assertKeypadNumber(edited)
            assertNoAutomaticCall(observedCall)
        }
    }

    @Test fun aNewActionDialSupersedesTheEarlierNumber_onTheExistingActivity() {
        val initial = "+12025550184"
        val replacement = "+12025550186"
        withDialScenario(initial) { scenario, observedCall ->
            assertKeypadNumber(initial)
            scenario.onActivity { activity ->
                activity.startActivity(dialIntent(activity, replacement).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            assertKeypadNumber(replacement)
            scenario.onActivity { activity ->
                // onNewIntent must update this Activity, rather than leaving a
                // different Activity above an unchanged original scenario.
                assertEquals(Intent.ACTION_DIAL, activity.intent.action)
                assertEquals(replacement, activity.intent.data?.schemeSpecificPart)
            }
            assertNoAutomaticCall(observedCall)
        }
    }

    private fun withDialScenario(
        number: String,
        block: (ActivityScenario<MainActivity>, AtomicBoolean) -> Unit,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command),
        ).bufferedReader().use { it.readText().trim() }

        assertEquals("com.scaller.premium.preview", context.packageName)
        assertEquals("Refusing dial-intent testing outside an emulator", "1", shell("getprop ro.kernel.qemu"))
        assertEquals("The disposable owner user is required", "0", shell("am get-current-user"))
        assertEquals("Host must provision the preview Phone app before instrumentation", context.packageName,
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage)
        assertEquals("Missing Phone permission must not mask an accidental call request", PackageManager.PERMISSION_GRANTED,
            ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE))
        assertTrue("Test must start without an active call", CallController.state.value.calls.isEmpty())

        val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val observedCall = AtomicBoolean(false)
        instrumentation.runOnMainSync {
            observerScope.launch {
                CallController.state.collect { if (it.calls.isNotEmpty()) observedCall.set(true) }
            }
        }
        try {
            val intent = dialIntent(context, number).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                try {
                    block(scenario, observedCall)
                } finally {
                    // ActivityScenario 1.7 matches lifecycle callbacks against
                    // its original launch URI. Production correctly setIntent
                    // to the new ACTION_DIAL URI, so restore metadata only for
                    // teardown, after all replacement/no-call assertions.
                    scenario.onActivity { activity -> activity.intent = Intent(intent) }
                }
            }
        } finally {
            observerScope.cancel()
        }
    }

    private fun dialIntent(context: Context, number: String): Intent =
        Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).setClass(context, MainActivity::class.java)

    private fun assertKeypadNumber(number: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("dialer-number") and hasText(number)).fetchSemanticsNodes().size == 1
        }
        compose.onNode(tabRole and hasText("Keypad")).assertIsSelected()
        compose.onNodeWithTag("dialer-number").assertTextContains(number).assertIsDisplayed()
    }

    private fun assertNoAutomaticCall(observedCall: AtomicBoolean) {
        compose.waitForIdle()
        // Observe rather than inspecting a single frame: an incorrectly queued
        // account lookup/call request could finish after the number is displayed.
        val unexpectedCall = runBlocking {
            withTimeoutOrNull(1_000L) { CallController.state.first { it.calls.isNotEmpty() } }
        }
        assertNull("ACTION_DIAL must never create a Telecom call", unexpectedCall)
        assertFalse("No call may have appeared and then disappeared during the scenario", observedCall.get())
        assertTrue(CallController.state.value.calls.isEmpty())
    }
}
