package com.scaller.premium.ui

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.provider.CallLog
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.MainActivity
import com.scaller.premium.data.CallHistoryActions
import com.scaller.premium.telecom.CallController
import com.scaller.premium.testutil.captureDisplayPreview
import com.scaller.premium.testutil.capturePreview
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the actual Activity callbacks with exact-ID fixtures on a disposable emulator. */
@RunWith(AndroidJUnit4::class)
class CallHistoryFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Test
    fun cancelPreservesRows_confirmDeletesOne_andEditOnlyFillsKeypad() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command),
        ).bufferedReader().use { it.readText().trim() }

        // Assertions deliberately fail rather than silently skipping on an unsafe target.
        assertEquals("com.scaller.premium.preview", context.packageName)
        assertEquals("Refusing provider changes outside an emulator", "1", shell("getprop ro.kernel.qemu"))
        assertEquals("The disposable owner user is required", "0", shell("am get-current-user"))
        assertNull("Host must grant default Phone and WRITE_CALL_LOG before instrumentation",
            CallHistoryActions.accessFailure(context))
        assertEquals(PackageManager.PERMISSION_GRANTED,
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG))
        assertTrue("Test must start without an active call", CallController.state.value.calls.isEmpty())

        val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val observedCall = AtomicBoolean(false)
        compose.runOnIdle {
            observerScope.launch {
                CallController.state.collect { if (it.calls.isNotEmpty()) observedCall.set(true) }
            }
        }
        try {
            SyntheticHistory(context).use { fixture ->
                val number = "+12025550179"
                val selectedId = fixture.insert("Fixture delete target", number)
                val editId = fixture.insert("Fixture edit target", number)
                fixture.insert("Fixture untouched target", number)
                val before = fixture.rows()
                assertEquals(3, before.size)

                compose.activityRule.scenario.recreate()
                compose.onNode(tabRole and hasText("Recents")).performClick()
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("Select").fetchSemanticsNodes().size == 1
                }
                searchHistory("Fixture delete target")
                showRecord(selectedId, "Fixture delete target")
                capturePreview(compose.onRoot(), "feature-history-filtered-row.png")
                compose.onNodeWithText("More").performClick()
                compose.onNodeWithText("Delete this call").performClick()
                compose.onNodeWithText("Delete this call?").assertIsDisplayed()
                captureDisplayPreview("feature-history-delete-confirmation.png")
                assertEquals("Opening confirmation must not write to call history", before, fixture.rows())
                compose.onNodeWithText("Cancel").performClick()
                try {
                    assertEquals("Cancel must preserve every inserted field", before, fixture.rows())
                    showRecord(selectedId, "Fixture delete target")
                } catch (failure: Throwable) {
                    // Preserve the original assertion; the post-suite launcher
                    // screenshot cannot show a failed dialog/IME transition.
                    runCatching { captureDisplayPreview("feature-history-post-cancel.png") }
                        .exceptionOrNull()?.let(failure::addSuppressed)
                    throw failure
                }
                compose.onNodeWithText("More").performClick()
                compose.onNodeWithText("Delete this call").performClick()
                compose.onNodeWithText("Delete").performClick()
                compose.waitUntil(10_000) { selectedId !in fixture.rows() }
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("Delete this call?").fetchSemanticsNodes().isEmpty()
                }
                assertEquals("Other calls for the same number must keep their original metadata",
                    before.filterKeys { it != selectedId }, fixture.rows())

                compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("Select").fetchSemanticsNodes().size == 1
                }
                searchHistory("Fixture edit target")
                showRecord(editId, "Fixture edit target")
                compose.onNodeWithText("More").performClick()
                compose.onNodeWithText("Edit number before call").performClick()
                compose.onNode(tabRole and hasText("Keypad")).assertIsSelected()
                compose.onNodeWithTag("dialer-number").assertTextContains(number).assertIsDisplayed()
                compose.waitForIdle()
                assertEquals("Edit must not change the original history records",
                    before.filterKeys { it != selectedId }, fixture.rows())
                assertFalse("Editing must not start an observed Telecom call", observedCall.get())
                assertTrue(CallController.state.value.calls.isEmpty())
            }
        } finally {
            observerScope.cancel()
        }
    }

    private fun searchHistory(name: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onNode(hasSetTextAction()).performTextReplacement(name)
        // Search changes the LazyColumn's item topology. Dismiss the IME before
        // scrolling so its focus/viewport adjustment cannot bring the header back.
        closeSoftKeyboard()
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("1 shown").fetchSemanticsNodes().size == 1
        }
        compose.onNode(hasSetTextAction()).assertTextContains(name)
    }

    private fun showRecord(id: Long, name: String) {
        // A dismissed dialog can restore its previous editor focus and IME.
        // Settle that window before choosing coordinates in the lazy list.
        closeSoftKeyboard()
        compose.waitForIdle()
        // Address the exact fixture record, then fetch fresh semantics after the
        // lazy list composes it. Never carry a child interaction through scrolling.
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("recent:$id")
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("More").fetchSemanticsNodes().size == 1
        }
        compose.onNode(hasText(name) and !hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithText("More").performScrollTo()
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("More").fetchSemanticsNodes().size == 1 &&
                compose.onNodeWithText("More").isDisplayed()
        }
        compose.onNodeWithText("More").assertIsDisplayed()
    }

    private data class FixtureRow(val name: String, val number: String, val date: Long, val duration: Long, val type: Int)

    private class SyntheticHistory(context: Context) : Closeable {
        private val resolver = context.contentResolver
        private val insertedIds = mutableListOf<Long>()

        fun insert(name: String, number: String): Long {
            val values = ContentValues().apply {
                put(CallLog.Calls.CACHED_NAME, name)
                put(CallLog.Calls.NUMBER, number)
                put(CallLog.Calls.NUMBER_PRESENTATION, TelecomManager.PRESENTATION_ALLOWED)
                put(CallLog.Calls.DATE, 1_700_010_000_000L + insertedIds.size * 60_000L)
                put(CallLog.Calls.DURATION, 12L + insertedIds.size)
                put(CallLog.Calls.TYPE, CallLog.Calls.OUTGOING_TYPE)
                put(CallLog.Calls.NEW, 0)
            }
            val uri = checkNotNull(resolver.insert(CallLog.Calls.CONTENT_URI, values))
            return ContentUris.parseId(uri).also { insertedIds += it }
        }

        fun rows(): Map<Long, FixtureRow> {
            if (insertedIds.isEmpty()) return emptyMap()
            val columns = arrayOf(CallLog.Calls._ID, CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER,
                CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE)
            val selection = "${CallLog.Calls._ID} IN (${insertedIds.joinToString(",") { "?" }})"
            return checkNotNull(resolver.query(CallLog.Calls.CONTENT_URI, columns, selection,
                insertedIds.map(Long::toString).toTypedArray(), null)).use { cursor ->
                buildMap {
                    while (cursor.moveToNext()) put(cursor.getLong(0), FixtureRow(cursor.getString(1),
                        cursor.getString(2), cursor.getLong(3), cursor.getLong(4), cursor.getInt(5)))
                }
            }
        }

        override fun close() {
            var failure: Exception? = null
            for (id in insertedIds) {
                try {
                    resolver.delete(CallLog.Calls.CONTENT_URI, "${CallLog.Calls._ID} = ?", arrayOf(id.toString()))
                } catch (error: Exception) {
                    if (failure == null) failure = error else failure.addSuppressed(error)
                }
            }
            failure?.let { throw it }
            assertTrue("All synthetic fixture IDs must be cleaned up", rows().isEmpty())
        }
    }
}
