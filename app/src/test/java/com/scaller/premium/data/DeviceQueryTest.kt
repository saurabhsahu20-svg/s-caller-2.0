package com.scaller.premium.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class DeviceQueryTest {
    @Test
    fun canceledOldRefreshCannotOverwriteNewResultsWithAnError() = runBlocking {
        val queryStarted = CompletableDeferred<Unit>()
        var visibleRows: List<String> = emptyList()
        var loadError: String? = null

        // Simulates the first query, which an ON_RESUME refresh replaces.
        val staleRefresh = launch(start = CoroutineStart.UNDISPATCHED) {
            deviceQuery<List<String>> {
                queryStarted.complete(Unit)
                awaitCancellation()
            }.onSuccess { visibleRows = it; loadError = null }
                .onFailure { loadError = "Unable to load" }
        }
        queryStarted.await()
        deviceQuery { listOf("new row") }.onSuccess { visibleRows = it; loadError = null }
        // With plain runCatching, this cancellation executes onFailure and corrupts the new UI.
        staleRefresh.cancelAndJoin()

        assertEquals(listOf("new row"), visibleRows)
        assertEquals(null, loadError)
    }

    @Test
    fun realProviderFailureIsStillReturnedForErrorUi() = runBlocking {
        val denied = SecurityException("Access revoked")
        val result = deviceQuery<List<String>> { throw denied }
        assertSame(denied, result.exceptionOrNull())
    }
}
