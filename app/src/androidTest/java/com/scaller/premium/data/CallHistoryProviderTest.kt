package com.scaller.premium.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.provider.CallLog
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.Closeable
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real provider integration, restricted to the disposable owner-user emulator.
 * The host runner grants the role and permissions BEFORE starting instrumentation:
 * changing/revoking them in this process can terminate the complete test suite.
 * Only IDs returned by this fixture's own inserts are queried or deleted.
 */
@RunWith(AndroidJUnit4::class)
class CallHistoryProviderTest {
    @Test
    fun confirmedIdsDeleteOnlyThoseRows_andPreserveOtherCallsForTheSameNumbers() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command),
        ).bufferedReader().use { it.readText().trim() }

        assertEquals("Provider tests must use the preview application", "com.scaller.premium.preview", context.packageName)
        assertEquals("Refusing provider changes outside an emulator", "1", shell("getprop ro.kernel.qemu"))
        assertEquals("Provider tests require the disposable owner user", "0", shell("am get-current-user"))
        assertNull("Host must provision the Phone role and WRITE_CALL_LOG before instrumentation",
            CallHistoryActions.accessFailure(context))
        assertEquals("Host must grant read access for exact-ID fixture verification", PackageManager.PERMISSION_GRANTED,
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG))

        SyntheticCallLog(context).use { fixture ->
            val first = fixture.insert("+12025550177", CallLog.Calls.INCOMING_TYPE)
            fixture.insert("+12025550177", CallLog.Calls.OUTGOING_TYPE)
            val second = fixture.insert("+12025550178", CallLog.Calls.MISSED_TYPE)
            // Freeze the confirmed IDs, then add a newer call for the same number.
            // Neither this row nor an older unselected row belongs to the deletion.
            val confirmedIds = listOf(second, first, first)
            fixture.insert("+12025550177", CallLog.Calls.INCOMING_TYPE)
            fixture.insert("+12025550178", CallLog.Calls.OUTGOING_TYPE)
            val before = fixture.rows()
            assertEquals("All synthetic rows must exist before exercising the writer", 5, before.size)

            val result = CallHistoryActions.deleteCalls(context, confirmedIds)

            assertTrue("The real provider must confirm the deletion: $result", result.completed)
            assertEquals(2, result.requestedCount)
            assertEquals(2, result.processedCount)
            assertEquals(2, result.deletedCount)
            assertFalse(result.outcomeUncertain)
            assertEquals("Same-number calls outside the confirmation must remain unchanged",
                before.filterKeys { it !in confirmedIds }, fixture.rows())
        }
    }

    private data class FixtureRow(val number: String, val date: Long, val duration: Long, val type: Int)

    private class SyntheticCallLog(context: Context) : Closeable {
        private val resolver = context.contentResolver
        private val insertedIds = mutableListOf<Long>()

        fun insert(number: String, type: Int): Long {
            val values = ContentValues().apply {
                put(CallLog.Calls.NUMBER, number)
                put(CallLog.Calls.DATE, 1_700_000_000_000L + insertedIds.size * 60_000L)
                put(CallLog.Calls.DURATION, if (type == CallLog.Calls.MISSED_TYPE) 0L else 12L)
                put(CallLog.Calls.TYPE, type)
                put(CallLog.Calls.NEW, 0)
            }
            val uri = checkNotNull(resolver.insert(CallLog.Calls.CONTENT_URI, values)) {
                "Call-log provider did not return a synthetic row URI"
            }
            return ContentUris.parseId(uri).also { insertedIds += it }
        }

        fun rows(): Map<Long, FixtureRow> {
            if (insertedIds.isEmpty()) return emptyMap()
            val projection = arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.DATE,
                CallLog.Calls.DURATION, CallLog.Calls.TYPE)
            val selection = "${CallLog.Calls._ID} IN (${insertedIds.joinToString(",") { "?" }})"
            return checkNotNull(resolver.query(CallLog.Calls.CONTENT_URI, projection, selection,
                insertedIds.map(Long::toString).toTypedArray(), null)).use { cursor ->
                buildMap {
                    while (cursor.moveToNext()) {
                        put(cursor.getLong(0), FixtureRow(cursor.getString(1), cursor.getLong(2),
                            cursor.getLong(3), cursor.getInt(4)))
                    }
                }
            }
        }

        override fun close() {
            // Never clear the provider or select by number. Clean only IDs this
            // fixture inserted, including when a test assertion has failed.
            var failure: Throwable? = null
            for (id in insertedIds) {
                try {
                    resolver.delete(CallLog.Calls.CONTENT_URI, "${CallLog.Calls._ID} = ?", arrayOf(id.toString()))
                } catch (error: Exception) {
                    if (failure == null) failure = error else failure.addSuppressed(error)
                }
            }
            failure?.let { throw it }
            assertTrue("Synthetic call-log fixtures must be removed after the test", rows().isEmpty())
        }
    }
}
