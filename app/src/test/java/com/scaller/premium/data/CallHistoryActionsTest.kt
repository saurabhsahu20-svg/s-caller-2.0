package com.scaller.premium.data

import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class CallHistoryActionsTest {
    @Test fun emptyOrInvalidSelectionCannotReachAccessChecksOrProvider() {
        for (ids in listOf(emptyList(), listOf(1L, 0L), listOf(1L, -1L))) {
            var checks = 0
            var writes = 0
            val result = deleteConfirmedCallIds(ids, checkAccess = { checks++; null }) { writes++; 1 }
            assertEquals(if (ids.isEmpty()) CallLogDeleteFailure.EMPTY_SELECTION else CallLogDeleteFailure.INVALID_SELECTION, result.failure)
            assertEquals(0, checks)
            assertEquals(0, writes)
            assertEquals(0, result.deletedCount)
        }
    }

    @Test fun onlyConfirmedIdsAreBound_notEveryCallForTheSameNumber() {
        // Two unselected rows deliberately share the selected rows' number.
        val ledger = linkedMapOf(7L to "+15551230001", 8L to "+15551230001",
            42L to "+15551230002", 43L to "+15551230002")
        val result = deleteConfirmedCallIds(listOf(42L, 7L, 42L), checkAccess = { null }) { batch ->
            assertEquals("_id IN (?,?)", batch.selection)
            assertArrayEquals(arrayOf("7", "42"), batch.selectionArgs)
            assertFalse(batch.selection.contains("number", ignoreCase = true))
            batch.ids.count { ledger.remove(it) != null }
        }
        assertTrue(result.completed)
        assertEquals(2, result.requestedCount)
        assertEquals(2, result.deletedCount)
        assertEquals(2, result.processedCount)
        assertEquals(setOf(8L, 43L), ledger.keys)
    }

    @Test fun roleOrPermissionDenialPreventsAnyWrite() {
        for (failure in listOf(CallLogDeleteFailure.DEFAULT_PHONE_REQUIRED, CallLogDeleteFailure.PERMISSION_REQUIRED)) {
            var writes = 0
            val result = deleteConfirmedCallIds(listOf(7L), checkAccess = { failure }) { writes++; 1 }
            assertEquals(failure, result.failure)
            assertEquals(0, writes)
            assertEquals(0, result.processedCount)
            assertFalse(result.outcomeUncertain)
        }
    }

    @Test fun accessIsRecheckedBetweenBoundedBatches_andRemainingIdsAreNotTouched() {
        val allIds = (1L..401L).toList()
        val visited = mutableListOf<Long>()
        var checks = 0
        val result = deleteConfirmedCallIds(allIds, checkAccess = {
            if (++checks == 1) null else CallLogDeleteFailure.PERMISSION_REQUIRED
        }) { batch ->
            assertTrue(batch.selectionArgs.size <= 200)
            visited += batch.ids
            batch.ids.size
        }
        assertEquals((1L..200L).toList(), visited)
        assertEquals(2, checks)
        assertEquals(401, result.requestedCount)
        assertEquals(200, result.deletedCount)
        assertEquals(200, result.processedCount)
        assertEquals(CallLogDeleteFailure.PERMISSION_REQUIRED, result.failure)
        assertFalse(result.outcomeUncertain)
    }

    @Test fun aProviderFailurePreservesConfirmedCounts_andStopsLaterBatches() {
        var attempts = 0
        val result = deleteConfirmedCallIds((1L..401L).toList(), checkAccess = { null }) { batch ->
            if (++attempts == 2) throw IllegalStateException("Synthetic provider failure")
            batch.ids.size
        }
        assertEquals(2, attempts)
        assertEquals(200, result.deletedCount)
        assertEquals(200, result.processedCount)
        assertEquals(CallLogDeleteFailure.PROVIDER_FAILURE, result.failure)
        assertTrue("A failed IPC must not be described as an untouched batch", result.outcomeUncertain)
    }

    @Test fun concurrentMissingRowsAreNotCountedAsDeleted() {
        val result = deleteConfirmedCallIds(listOf(7L, 42L), checkAccess = { null }) { 0 }
        assertTrue(result.completed)
        assertEquals(2, result.requestedCount)
        assertEquals(2, result.processedCount)
        assertEquals(0, result.deletedCount)
        assertFalse(result.outcomeUncertain)
    }

    @Test fun providerAccessFailureOrInvalidCountIsNotReportedAsSuccess() {
        val access = deleteConfirmedCallIds(listOf(7L), checkAccess = { null }) { throw SecurityException("Synthetic denial") }
        assertEquals(CallLogDeleteFailure.PERMISSION_REQUIRED, access.failure)
        assertTrue(access.outcomeUncertain)
        for (count in listOf(-1, 2)) {
            val result = deleteConfirmedCallIds(listOf(7L), checkAccess = { null }) { count }
            assertEquals(CallLogDeleteFailure.PROVIDER_FAILURE, result.failure)
            assertEquals(0, result.deletedCount)
            assertTrue(result.outcomeUncertain)
        }
    }

    @Test fun cancellationBeforeAnotherBatchStopsFurtherWrites() {
        var before = 0
        var writes = 0
        assertThrows(CancellationException::class.java) {
            deleteConfirmedCallIds((1L..401L).toList(), checkAccess = { null }, beforeBatch = {
                if (++before == 2) throw CancellationException("Synthetic cancellation")
            }) { batch -> writes++; batch.ids.size }
        }
        assertEquals(1, writes)
    }
}
