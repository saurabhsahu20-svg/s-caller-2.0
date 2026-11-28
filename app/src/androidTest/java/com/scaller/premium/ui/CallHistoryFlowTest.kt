package com.scaller.premium.ui

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.CallLog
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.printToString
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
    fun groupedHistoryKeepsIndividualAndFrozenGroupDeletionScoped_andEditOnlyFillsKeypad() {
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
                val groupKey = "number:$number"
                val selectedId = fixture.insert("Fixture incoming", number, CallLog.Calls.INCOMING_TYPE)
                val outgoingId = fixture.insert("Fixture outgoing", number, CallLog.Calls.OUTGOING_TYPE)
                val missedId = fixture.insert("Fixture missed", number, CallLog.Calls.MISSED_TYPE)
                val unrelatedId = fixture.insert("Fixture other number", "+12025550181", CallLog.Calls.INCOMING_TYPE)
                val before = fixture.rows()
                assertEquals(4, before.size)

                compose.activityRule.scenario.recreate()
                compose.onNode(tabRole and hasText("Recents")).performClick()
                showGroupAction(groupKey, "History")
                compose.onAllNodesWithTag(groupTag(groupKey)).assertCountEquals(1)
                compose.onNode(groupContent(groupKey, "3 calls")).assertIsDisplayed()
                capturePreview(compose.onRoot(), "feature-history-grouped-row.png")

                requestIndividualDelete(groupKey, selectedId)
                captureDeleteConfirmation("feature-history-delete-confirmation.png")
                assertEquals("Opening confirmation must not write to call history", before, fixture.rows())
                compose.onNodeWithText("Cancel").performClick()
                waitForConfirmationToClose("Delete this call?")
                try {
                    assertEquals("Cancel must preserve every inserted field", before, fixture.rows())
                    requestIndividualDelete(groupKey, selectedId)
                } catch (failure: Throwable) {
                    // Preserve the original assertion; the post-suite launcher
                    // screenshot cannot show a failed dialog/IME transition.
                    runCatching { captureDisplayPreview("feature-history-post-cancel.png") }
                        .exceptionOrNull()?.let(failure::addSuppressed)
                    throw failure
                }
                compose.onNodeWithText("Delete").performClick()
                compose.waitUntil(10_000) { selectedId !in fixture.rows() }
                waitForConfirmationToClose("Delete this call?")
                val afterIndividual = before.filterKeys { it != selectedId }
                assertEquals("Other calls for the same number must keep their original metadata",
                    afterIndividual, fixture.rows())
                waitForDeletionFeedbackToClear(1)

                showGroupAction(groupKey, "More")
                compose.onNode(groupContent(groupKey, "2 calls")).assertIsDisplayed()
                chooseGroupMenuAction(groupKey, "Delete group")
                compose.onNodeWithText("Delete 2 calls?").assertIsDisplayed()
                assertEquals("A group request must still wait for confirmation", afterIndividual, fixture.rows())
                captureDeleteConfirmation("feature-history-group-delete-confirmation.png")

                // A new same-number record arrives after the dialog freezes its
                // two selected IDs, but before the user presses its Delete button.
                val frozenIds = setOf(outgoingId, missedId)
                val newId = fixture.insert("Fixture later incoming", number, CallLog.Calls.INCOMING_TYPE)
                val expectedSurvivors = fixture.rows().filterKeys { it !in frozenIds }
                assertEquals(setOf(unrelatedId, newId), expectedSurvivors.keys)
                compose.onNodeWithText("Delete").performClick()
                compose.waitUntil(10_000) { fixture.rows().keys.none { it in frozenIds } }
                waitForConfirmationToClose("Delete 2 calls?")
                assertEquals("Frozen group deletion must preserve the newly arrived call and the other number",
                    expectedSurvivors, fixture.rows())
                waitForDeletionFeedbackToClear(2)

                showGroupAction(groupKey, "More")
                compose.onNode(groupContent(groupKey, "1 call")).assertIsDisplayed()
                chooseGroupMenuAction(groupKey, "Edit number before call")
                compose.onNode(tabRole and hasText("Keypad")).assertIsSelected()
                compose.onNodeWithTag("dialer-number").assertTextContains(number).assertIsDisplayed()
                compose.waitForIdle()
                assertEquals("Edit must not change the original history records",
                    expectedSurvivors, fixture.rows())
                assertFalse("Editing must not start an observed Telecom call", observedCall.get())
                assertTrue(CallController.state.value.calls.isEmpty())
            }
        } finally {
            observerScope.cancel()
        }
    }

    private fun groupTag(key: String): String = "history-group:$key"

    private fun groupContent(key: String, text: String): SemanticsMatcher =
        hasText(text) and hasAnyAncestor(hasTestTag(groupTag(key)))

    private fun showGroupAction(key: String, action: String) {
        closeSoftKeyboard()
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("history-details-list").fetchSemanticsNodes().isEmpty()
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Select").fetchSemanticsNodes().size == 1
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToKey(groupTag(key))
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag(groupTag(key)).fetchSemanticsNodes().size == 1
        }
        val target = hasTestTag(if (action == "History") "history-row:$key" else "history-more:$key")
        compose.onNode(target).performScrollTo()
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            compose.onAllNodes(target).fetchSemanticsNodes().size == 1 && compose.onNode(target).isDisplayed()
        }
        compose.onNode(target).assertIsDisplayed()
    }

    private fun requestIndividualDelete(groupKey: String, recordId: Long) {
        showGroupAction(groupKey, "History")
        compose.onNodeWithTag("history-row:$groupKey").performTouchInput { click(Offset(width * .25f, centerY)) }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("history-details-list").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithTag("history-details-list").performScrollToKey("detail:$recordId")
        val deleteTag = "history-record-delete:$recordId"
        compose.onNodeWithTag(deleteTag).performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithTag(deleteTag).assertIsDisplayed()
        compose.onNodeWithTag(deleteTag).performClick()
        compose.onNodeWithText("Delete this call?").assertIsDisplayed()
    }

    private fun waitForConfirmationToClose(title: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(title).fetchSemanticsNodes().isEmpty()
        }
        compose.waitForIdle()
    }

    private fun waitForDeletionFeedbackToClear(count: Int) {
        val feedback = "Deleted $count call ${if (count == 1) "entry" else "entries"}."
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(feedback).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText(feedback).assertIsDisplayed()
        // Scaffold overlays this transient Snackbar on the bottom of the list.
        // A row's More button can be in bounds while the Snackbar intercepts
        // its physical tap, so observe the complete feedback lifecycle first.
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(feedback).fetchSemanticsNodes().isEmpty()
        }
        compose.waitForIdle()
    }

    private fun chooseGroupMenuAction(groupKey: String, action: String) {
        try {
            compose.onNodeWithTag("history-more:$groupKey").performTouchInput { click() }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText(action).fetchSemanticsNodes().size == 1
            }
            compose.onNodeWithText(action).assertIsDisplayed()
            compose.onNodeWithText(action).performTouchInput { click() }
        } catch (failure: Throwable) {
            // Keep the original failure and the actual menu state; the runner's
            // later launcher screenshot cannot diagnose an intercepted tap.
            runCatching { captureDisplayPreview("feature-history-group-menu-failure.png") }
                .exceptionOrNull()?.let(failure::addSuppressed)
            runCatching {
                val roots = compose.onAllNodes(isRoot(), useUnmergedTree = true).printToString(maxDepth = 12)
                failure.addSuppressed(AssertionError("History menu '$action' semantics:\n$roots"))
            }.exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
    }

    private fun captureDeleteConfirmation(filename: String) {
        compose.waitForIdle()
        if (Build.VERSION.SDK_INT >= 28) {
            // Capture the asserted dialog window itself. A display screenshot
            // can still contain the old surface during the sheet-to-alert swap.
            capturePreview(compose.onNode(isDialog()), filename)
        } else {
            // Compose cannot capture a Dialog node on Android 8.
            captureDisplayPreview(filename)
        }
    }

    private data class FixtureRow(val name: String, val number: String, val date: Long, val duration: Long, val type: Int)

    private class SyntheticHistory(context: Context) : Closeable {
        private val resolver = context.contentResolver
        private val insertedIds = mutableListOf<Long>()

        fun insert(name: String, number: String, type: Int): Long {
            val values = ContentValues().apply {
                put(CallLog.Calls.CACHED_NAME, name)
                put(CallLog.Calls.NUMBER, number)
                put(CallLog.Calls.COUNTRY_ISO, "US")
                put(CallLog.Calls.NUMBER_PRESENTATION, TelecomManager.PRESENTATION_ALLOWED)
                put(CallLog.Calls.DATE, 1_700_010_000_000L + insertedIds.size * 86_400_000L)
                put(CallLog.Calls.DURATION, if (type == CallLog.Calls.MISSED_TYPE) 0L else 12L + insertedIds.size)
                put(CallLog.Calls.TYPE, type)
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
