package com.shilapi.xcertplay.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// CarLink: experiment p2p-keep-group.
class P2pKeepGroupTest {
    @Test fun aCloseKeepsOnlyAskedStableAndExistingGroups() {
        assertTrue(P2pKeepGroup.keepsOnClose(true, "DIRECT-xx-Car", true))
        assertFalse(P2pKeepGroup.keepsOnClose(false, "DIRECT-xx-Car", true))
        assertFalse("a random pair has no later session", P2pKeepGroup.keepsOnClose(true, null, true))
        assertFalse(P2pKeepGroup.keepsOnClose(true, "DIRECT-xx-Car", false))
    }

    @Test fun theSoftChannelIsNonDfsAndOnlyWithoutAStation() {
        assertEquals(5180, P2pKeepGroup.softFirst(5180, null))
        assertEquals(5745, P2pKeepGroup.softFirst(5745, null))
        assertNull(P2pKeepGroup.softFirst(5180, 5200))
        assertNull(P2pKeepGroup.softFirst(0, null))
        assertNull("DFS is never asked for", P2pKeepGroup.softFirst(5260, null))
        assertNull(P2pKeepGroup.softFirst(2437, null))
    }

    @Test fun theFixedChannelLeadsThePlanAndTheLadderStillFollows() {
        val remembered = P2pCreationRequest(P2pCreationMode.FIXED_5_GHZ, 5745)
        val plan = P2pStartupRecovery.plan(null, remembered, softFrequency = 5180)
        assertEquals(P2pCreationRequest(P2pCreationMode.FIXED_5_GHZ, 5180), plan.first())
        assertTrue("a refusal walks on to the rest of the ladder", plan.size > 2)
        assertTrue(plan.contains(P2pCreationRequest(P2pCreationMode.FIXED_5_GHZ, 5745)))
        assertTrue(plan.contains(P2pCreationRequest(P2pCreationMode.SYSTEM_DEFAULT)))
        assertEquals(1, plan.count { it.frequencyMHz == 5180 })
    }

    @Test fun aJoinedStationOrAManualChannelOverridesTheFixedChannel() {
        assertEquals(P2pStartupRecovery.plan(5200, null), P2pStartupRecovery.plan(5200, null, softFrequency = 5180))
        assertEquals(P2pStartupRecovery.plan(null, null, preferredChannel = 149),
            P2pStartupRecovery.plan(null, null, preferredChannel = 149, softFrequency = 5180))
        assertEquals("no soft channel: as before", P2pStartupRecovery.plan(null, null), P2pStartupRecovery.plan(null, null, softFrequency = null))
    }
}
