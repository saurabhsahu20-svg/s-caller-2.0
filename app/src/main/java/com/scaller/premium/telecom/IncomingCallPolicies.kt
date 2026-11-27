package com.scaller.premium.telecom

import kotlin.math.sqrt

/** Pure debounce state. A completed call ID stays completed until that call is removed. */
internal class FlipToSilencePolicy {
    private val completed = mutableSetOf<String>()
    private var targetId: String? = null
    private var faceDownSince: Long? = null
    private var lastSample: Long? = null

    val needsSensor: Boolean get() = targetId != null

    fun update(calls: List<CallInfo>, enabled: Boolean) {
        completed.retainAll(calls.map { it.id }.toSet())
        val next = if (enabled) calls.firstOrNull {
            it.state == CallStatus.RINGING && it.id !in completed
        }?.id else null
        if (next != targetId) {
            targetId = next
            resetSamples()
        }
    }

    fun silence(ids: Collection<String>) {
        completed.addAll(ids)
        if (targetId in completed) {
            targetId = null
            resetSamples()
        }
    }

    fun sample(timestampMillis: Long, x: Float, y: Float, z: Float): String? {
        val id = targetId ?: return null
        val last = lastSample
        if (last != null && (timestampMillis <= last || timestampMillis - last > MAX_SAMPLE_GAP_MS)) {
            resetSamples()
        }
        lastSample = timestampMillis
        val magnitude = sqrt(x * x + y * y + z * z)
        if (!magnitude.isFinite() || magnitude !in 7f..12f) {
            faceDownSince = null
            return null
        }
        val threshold = if (faceDownSince == null) -0.90f else -0.82f
        if (z / magnitude > threshold) {
            faceDownSince = null
            return null
        }
        val since = faceDownSince ?: timestampMillis.also { faceDownSince = it }
        if (timestampMillis - since < STABLE_FACE_DOWN_MS) return null
        silence(listOf(id))
        return id
    }

    fun pause() {
        targetId = null
        resetSamples()
    }

    private fun resetSamples() {
        faceDownSince = null
        lastSample = null
    }

    private companion object {
        const val STABLE_FACE_DOWN_MS = 700L
        const val MAX_SAMPLE_GAP_MS = 350L
    }
}

internal data class SavedNameAnnouncement(val callId: String, val savedName: String)

/** Never derives speech from CallInfo.displayName or the number supplied by Telecom. */
internal class SavedNameAnnouncementPolicy {
    private val attempted = mutableSetOf<String>()
    private val silenced = mutableSetOf<String>()

    fun reconcile(calls: List<CallInfo>) {
        val live = calls.map { it.id }.toSet()
        attempted.retainAll(live)
        silenced.retainAll(live)
    }

    fun next(calls: List<CallInfo>, enabled: Boolean, environmentAllows: Boolean): SavedNameAnnouncement? {
        reconcile(calls)
        if (!enabled || !environmentAllows || hasOtherConversation(calls)) return null
        val call = calls.firstOrNull {
            it.state == CallStatus.RINGING && it.id !in attempted && it.id !in silenced &&
                savedName(it) != null
        } ?: return null
        val announcement = SavedNameAnnouncement(call.id, savedName(call) ?: return null)
        attempted += call.id
        return announcement
    }

    fun mayContinue(
        announcement: SavedNameAnnouncement,
        calls: List<CallInfo>,
        enabled: Boolean,
        environmentAllows: Boolean,
    ): Boolean = enabled && environmentAllows && !hasOtherConversation(calls) &&
        announcement.callId !in silenced && calls.any {
            it.id == announcement.callId && it.state == CallStatus.RINGING &&
                savedName(it) == announcement.savedName
        }

    fun silence(ids: Collection<String>) { silenced.addAll(ids) }

    private fun hasOtherConversation(calls: List<CallInfo>) = calls.any {
        it.state in setOf(CallStatus.ACTIVE, CallStatus.HOLDING, CallStatus.DIALING, CallStatus.CONNECTING)
    }

    private fun savedName(call: CallInfo): String? = call.savedContactName
        ?.replace(Regex("[\\p{Cc}\\p{Cf}]+"), " ")
        ?.trim()?.replace(Regex("\\s+"), " ")?.take(120)?.takeIf { name ->
            name.codePoints().anyMatch(Character::isLetter)
        }
}
