package com.scaller.premium.telecom

import org.junit.Assert.*
import org.junit.Test

class FlipToSilencePolicyTest {
    private fun call(id: String = "ring-1", status: CallStatus = CallStatus.RINGING) =
        CallInfo(id, "Caller", "123", state = status)
    private fun down(policy: FlipToSilencePolicy, time: Long) = policy.sample(time, 0f, 0f, -9.8f)

    @Test fun stableFaceDownRequiresSevenHundredMilliseconds() {
        val policy = FlipToSilencePolicy()
        policy.update(listOf(call()), true)
        for (time in 0L..600L step 100) assertNull(down(policy, time))
        assertEquals("ring-1", down(policy, 700))
        assertFalse(policy.needsSensor)
        assertNull(down(policy, 800))
    }

    @Test fun vibrationUsesHysteresisButSidewaysRestartsTheTimer() {
        val policy = FlipToSilencePolicy()
        policy.update(listOf(call()), true)
        assertNull(down(policy, 0))
        for (time in 100L..500L step 100) assertNull(policy.sample(time, 6f, 0f, -9.8f))
        assertNull(policy.sample(600, 8f, 0f, -5f))
        for (time in 700L..1300L step 100) assertNull(down(policy, time))
        assertEquals("ring-1", down(policy, 1400))
    }

    @Test fun tiltAloneDoesNotStartTheGesture() {
        val policy = FlipToSilencePolicy()
        policy.update(listOf(call()), true)
        for (time in 0L..1500L step 100) assertNull(policy.sample(time, 6f, 0f, -9.8f))
    }

    @Test fun missingSamplesCannotCountAsStableFaceDownTime() {
        val policy = FlipToSilencePolicy()
        policy.update(listOf(call()), true)
        assertNull(down(policy, 0))
        assertNull(down(policy, 100))
        for (time in 1000L..1600L step 100) assertNull(down(policy, time))
        assertEquals("ring-1", down(policy, 1700))
    }

    @Test fun disabledOrAnsweredCallsCancelPendingGesture() {
        val policy = FlipToSilencePolicy()
        policy.update(listOf(call()), true)
        for (time in 0L..500L step 100) down(policy, time)
        policy.update(listOf(call()), false)
        assertFalse(policy.needsSensor)
        assertNull(down(policy, 700))
        policy.update(listOf(call()), true)
        assertNull(down(policy, 800))
        policy.update(listOf(call(status = CallStatus.ACTIVE)), true)
        assertFalse(policy.needsSensor)
        assertNull(down(policy, 1500))
    }

    @Test fun changingCallsDoesNotReuseACompletedOrPartlyCompletedGesture() {
        val policy = FlipToSilencePolicy()
        policy.update(listOf(call()), true)
        for (time in 0L..500L step 100) down(policy, time)
        policy.update(listOf(call("ring-2")), true)
        for (time in 600L..1200L step 100) assertNull(down(policy, time))
        assertEquals("ring-2", down(policy, 1300))
        policy.update(listOf(call("ring-2")), false)
        policy.update(listOf(call("ring-2")), true)
        assertFalse(policy.needsSensor)
    }

    @Test fun pauseAndInvalidMotionDiscardElapsedTime() {
        val policy = FlipToSilencePolicy()
        policy.update(listOf(call()), true)
        for (time in 0L..500L step 100) down(policy, time)
        policy.pause()
        assertNull(down(policy, 700))
        policy.update(listOf(call()), true)
        assertNull(down(policy, 800))
        assertNull(policy.sample(900, Float.NaN, 0f, -9.8f))
        for (time in 1000L..1600L step 100) assertNull(down(policy, time))
        assertEquals("ring-1", down(policy, 1700))
    }

    @Test fun silencingAllRingingCallsStopsSensorsUntilAFreshCall() {
        val policy = FlipToSilencePolicy()
        val ringing = listOf(call("a"), call("b"))
        policy.update(ringing, true)
        policy.silence(listOf("a", "b"))
        policy.update(ringing, true)
        assertFalse(policy.needsSensor)
        policy.update(emptyList(), true)
        policy.update(listOf(call("c")), true)
        assertTrue(policy.needsSensor)
    }
}
