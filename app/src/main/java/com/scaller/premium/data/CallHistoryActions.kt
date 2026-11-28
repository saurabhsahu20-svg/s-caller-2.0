package com.scaller.premium.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class CallLogDeleteFailure {
    EMPTY_SELECTION,
    INVALID_SELECTION,
    DEFAULT_PHONE_REQUIRED,
    PERMISSION_REQUIRED,
    PROVIDER_FAILURE,
}

/** Counts describe confirmed provider responses, including when a later batch fails. */
data class CallLogDeleteResult(
    val requestedCount: Int,
    val deletedCount: Int,
    val processedCount: Int,
    val failure: CallLogDeleteFailure? = null,
    val outcomeUncertain: Boolean = false,
) {
    val completed: Boolean get() = failure == null
    val notConfirmedDeletedCount: Int get() = (requestedCount - deletedCount).coerceAtLeast(0)
}

/** Only a previously confirmed set of call-log IDs may reach this writer. */
object CallHistoryActions {
    fun accessFailure(context: Context): CallLogDeleteFailure? = try {
        when {
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage != context.packageName ->
                CallLogDeleteFailure.DEFAULT_PHONE_REQUIRED
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) != PackageManager.PERMISSION_GRANTED ->
                CallLogDeleteFailure.PERMISSION_REQUIRED
            else -> null
        }
    } catch (_: RuntimeException) {
        CallLogDeleteFailure.PROVIDER_FAILURE
    }

    suspend fun deleteCalls(context: Context, confirmedIds: Collection<Long>): CallLogDeleteResult {
        // Freeze the confirmation scope before dispatching to IO. Later selection changes
        // must not widen an operation that the user has already confirmed.
        val ids = confirmedIds.toList()
        return withContext(Dispatchers.IO) {
            deleteConfirmedCallIds(
                ids = ids,
                checkAccess = { accessFailure(context) },
                beforeBatch = { coroutineContext.ensureActive() },
                delete = { batch ->
                    context.contentResolver.delete(CallLog.Calls.CONTENT_URI, batch.selection, batch.selectionArgs)
                },
            )
        }
    }
}

/** Bounded arguments work with providers that retain SQLite's older binding limit. */
internal data class CallLogDeleteBatch(val ids: List<Long>) {
    val selection: String = "${CallLog.Calls._ID} IN (${ids.joinToString(",") { "?" }})"
    val selectionArgs: Array<String> = ids.map(Long::toString).toTypedArray()
}

internal fun deleteConfirmedCallIds(
    ids: Collection<Long>,
    checkAccess: () -> CallLogDeleteFailure?,
    beforeBatch: () -> Unit = {},
    delete: (CallLogDeleteBatch) -> Int,
): CallLogDeleteResult {
    val confirmed = ids.distinct().sorted()
    if (confirmed.isEmpty()) return CallLogDeleteResult(0, 0, 0, CallLogDeleteFailure.EMPTY_SELECTION)
    if (confirmed.any { it <= 0 }) {
        return CallLogDeleteResult(confirmed.size, 0, 0, CallLogDeleteFailure.INVALID_SELECTION)
    }
    var deleted = 0
    var processed = 0
    for (chunk in confirmed.chunked(200)) {
        beforeBatch()
        val access = try {
            checkAccess()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            CallLogDeleteFailure.PROVIDER_FAILURE
        }
        if (access != null) return CallLogDeleteResult(confirmed.size, deleted, processed, access)
        val removed = try {
            delete(CallLogDeleteBatch(chunk))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            // An IPC failure can happen after the provider has changed rows. Do not
            // claim the failing batch was untouched, or continue with later batches.
            return CallLogDeleteResult(confirmed.size, deleted, processed,
                CallLogDeleteFailure.PERMISSION_REQUIRED, outcomeUncertain = true)
        } catch (_: RuntimeException) {
            return CallLogDeleteResult(confirmed.size, deleted, processed,
                CallLogDeleteFailure.PROVIDER_FAILURE, outcomeUncertain = true)
        }
        if (removed !in 0..chunk.size) {
            return CallLogDeleteResult(confirmed.size, deleted, processed,
                CallLogDeleteFailure.PROVIDER_FAILURE, outcomeUncertain = true)
        }
        deleted += removed
        processed += chunk.size
    }
    return CallLogDeleteResult(confirmed.size, deleted, processed)
}
