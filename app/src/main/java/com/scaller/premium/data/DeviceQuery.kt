package com.scaller.premium.data

import kotlinx.coroutines.CancellationException

/** Lifecycle cancellation is control flow, never a failed permission/provider query. */
internal suspend fun <T> deviceQuery(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}
