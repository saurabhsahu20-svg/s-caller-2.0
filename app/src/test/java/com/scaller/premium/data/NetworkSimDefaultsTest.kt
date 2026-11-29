package com.scaller.premium.data

import org.junit.Assert.*
import org.junit.Test

class NetworkSimDefaultsTest {
    private val first = SystemSimProfile(4, 0, "Carrier A")
    private val second = SystemSimProfile(27, 1, "Carrier B")

    @Test fun smsAndDataDefaultsRemainIndependentAcrossListReordering() {
        val snapshot = NetworkSimDefaults(NetworkSimReadState.AVAILABLE, listOf(second, first), 4, 27)
        assertEquals("Carrier A · SIM 1", snapshot.smsSummary)
        assertEquals("Carrier B · SIM 2", snapshot.dataSummary)
    }

    @Test fun missingDefaultNeverFallsBackToTheOnlyVisibleSim() {
        val snapshot = NetworkSimDefaults(NetworkSimReadState.AVAILABLE, listOf(first), 99, null)
        assertEquals("Choose or review the default in phone settings", snapshot.smsSummary)
        assertEquals(snapshot.smsSummary, snapshot.dataSummary)
        assertFalse(snapshot.smsSummary.contains("Carrier A"))
        assertEquals("Choose or review the default in phone settings",
            snapshot.copy(profiles = emptyList()).smsSummary)
    }

    @Test fun deniedAndUnavailableQueriesNeverClaimThatThePhoneHasNoSim() {
        for (state in listOf(NetworkSimReadState.PERMISSION_REQUIRED, NetworkSimReadState.UNAVAILABLE, NetworkSimReadState.LOADING)) {
            val snapshot = NetworkSimDefaults(state)
            assertNotEquals("No active SIM", snapshot.smsSummary)
            assertNotEquals("No active SIM", snapshot.dataSummary)
        }
    }

    @Test fun noActiveSubscriptionsAndUnknownSlotStayHonest() {
        assertEquals("No active SIM", NetworkSimDefaults(NetworkSimReadState.AVAILABLE).smsSummary)
        val snapshot = NetworkSimDefaults(NetworkSimReadState.AVAILABLE, listOf(first.copy(slotIndex = -1)), 4, 4)
        assertEquals("Carrier A", snapshot.smsSummary)
    }
}
