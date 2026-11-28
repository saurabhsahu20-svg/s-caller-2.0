package com.scaller.premium.telecom

/**
 * Prevent duplicate submission while Telecom has not reported a new call yet.
 * Owned by the UI thread, independently of the editable/pending request state.
 * All timestamps must come from the same monotonic clock.
 */
class OutgoingDispatchGuard {
    private data class Pending(
        val number: String,
        val accountKey: String?,
        val startedAtMs: Long,
        val existingCallIds: Set<String>,
    )

    private var nextToken = 0L
    private val pending = linkedMapOf<Long, Pending>()

    /** Null means an overlapping request is already awaiting Telecom observation. */
    fun tryBegin(number: String, accountKey: String?, nowMs: Long, callIds: Set<String>): Long? {
        require(nowMs >= 0) { "Use a nonnegative monotonic timestamp." }
        val normalized = normalizeOutgoingNumber(number)
        pending.entries.removeAll { (_, request) -> nowMs - request.startedAtMs >= 3_000L }
        // The snapshot supplied by the caller is also a fresh observation. This
        // avoids depending on a separate UI observation effect's scheduling.
        observe(callIds)
        if (pending.values.any { request ->
                request.number == normalized &&
                    (request.accountKey == null || accountKey == null || request.accountKey == accountKey)
            }) return null

        val token = ++nextToken
        pending[token] = Pending(normalized, accountKey, nowMs, callIds.toSet())
        return token
    }

    /** An already-active call, a removal, or an unchanged list is not new-call proof. */
    fun observe(callIds: Set<String>) {
        pending.entries.removeAll { (_, request) -> callIds.any { it !in request.existingCallIds } }
    }

    /** A late failure from an older submission cannot release another request. */
    fun failed(token: Long) {
        pending.remove(token)
    }
}
