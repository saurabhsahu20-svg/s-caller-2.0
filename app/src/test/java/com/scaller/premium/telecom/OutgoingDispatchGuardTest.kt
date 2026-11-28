package com.scaller.premium.telecom

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class OutgoingDispatchGuardTest {
    private val number = "+15551230005"

    @Test fun rapidRepeatUsesTheNormalizedDestination() {
        val guard = OutgoingDispatchGuard()
        assertNotNull(guard.tryBegin("+1 (555) 123-0005", "sim-a", 100, emptySet()))
        assertNull(guard.tryBegin(number, "sim-a", 101, emptySet()))
        assertNull(guard.tryBegin("+١٥٥٥١٢٣٠٠٠٥", "sim-a", 102, emptySet()))
    }

    @Test fun existingActiveCallAndItsRemovalDoNotReleasePendingSubmission() {
        val guard = OutgoingDispatchGuard()
        assertNotNull(guard.tryBegin(number, null, 100, setOf("active-call")))
        guard.observe(setOf("active-call"))
        assertNull(guard.tryBegin(number, null, 101, setOf("active-call")))
        guard.observe(emptySet())
        assertNull(guard.tryBegin(number, null, 102, emptySet()))
    }

    @Test fun aNewCallReleasesTheGuardAndBecomesTheNextBaseline() {
        val guard = OutgoingDispatchGuard()
        val first = guard.tryBegin(number, null, 100, setOf("active-call"))
        guard.observe(setOf("active-call", "new-call"))
        val next = guard.tryBegin(number, null, 101, setOf("active-call", "new-call"))
        assertNotNull(next)
        assertNotEquals(first, next)
        guard.observe(setOf("active-call", "new-call"))
        assertNull(guard.tryBegin(number, null, 102, setOf("active-call", "new-call")))
    }

    @Test fun freshSnapshotAtSubmissionDoesNotDependOnAnObservationEffectRunningFirst() {
        val guard = OutgoingDispatchGuard()
        assertNotNull(guard.tryBegin(number, null, 100, emptySet()))
        assertNotNull(guard.tryBegin(number, null, 101, setOf("new-call")))
    }

    @Test fun timeoutExpiresAtThreeSecondsAndAllowsAnExplicitRetry() {
        val guard = OutgoingDispatchGuard()
        val first = guard.tryBegin(number, null, 500, emptySet())
        assertNull(guard.tryBegin(number, null, 3_499, emptySet()))
        val retry = guard.tryBegin(number, null, 3_500, emptySet())
        assertNotNull(retry)
        assertNotEquals(first, retry)
        assertNull(guard.tryBegin(number, null, 3_501, emptySet()))
    }

    @Test fun failureReleasesOnlyItsTokenIncludingAfterAnExpiredRequestWasRetried() {
        val guard = OutgoingDispatchGuard()
        val first = checkNotNull(guard.tryBegin(number, null, 100, emptySet()))
        val retry = checkNotNull(guard.tryBegin(number, null, 3_100, emptySet()))
        guard.failed(first)
        assertNull(guard.tryBegin(number, null, 3_101, emptySet()))
        guard.failed(retry)
        assertNotNull(guard.tryBegin(number, null, 3_102, emptySet()))
    }

    @Test fun differentNumbersIncludingEmergencyRemainAvailableWithoutEvictingEarlierGuards() {
        val guard = OutgoingDispatchGuard()
        assertNotNull(guard.tryBegin(number, null, 100, emptySet()))
        assertNotNull(guard.tryBegin("+15551230006", null, 101, emptySet()))
        assertNotNull(guard.tryBegin("112", null, 102, emptySet()))
        assertNull(guard.tryBegin(number, null, 103, emptySet()))
    }

    @Test fun explicitDifferentAccountsAreDistinctButSystemDefaultOverlapsBoth() {
        val guard = OutgoingDispatchGuard()
        assertNotNull(guard.tryBegin(number, "sim-a", 100, emptySet()))
        assertNotNull(guard.tryBegin(number, "sim-b", 101, emptySet()))
        assertNull(guard.tryBegin(number, "sim-a", 102, emptySet()))
        assertNull(guard.tryBegin(number, null, 103, emptySet()))

        val defaultFirst = OutgoingDispatchGuard()
        assertNotNull(defaultFirst.tryBegin(number, null, 100, emptySet()))
        assertNull(defaultFirst.tryBegin(number, "sim-a", 101, emptySet()))
        assertNull(defaultFirst.tryBegin(number, "sim-b", 102, emptySet()))
    }

    @Test fun failingOneAccountDoesNotClearAnotherPendingAccount() {
        val guard = OutgoingDispatchGuard()
        val first = checkNotNull(guard.tryBegin(number, "sim-a", 100, emptySet()))
        assertNotNull(guard.tryBegin(number, "sim-b", 101, emptySet()))
        guard.failed(first)
        assertNotNull(guard.tryBegin(number, "sim-a", 102, emptySet()))
        assertNull(guard.tryBegin(number, "sim-b", 103, emptySet()))
    }

    @Test fun callIdBaselineIsASnapshotOfTheProvidedSet() {
        val guard = OutgoingDispatchGuard()
        val ids = mutableSetOf("active-call")
        assertNotNull(guard.tryBegin(number, null, 100, ids))
        ids += "new-call"
        guard.observe(ids)
        assertNotNull(guard.tryBegin(number, null, 101, ids))
    }
}
