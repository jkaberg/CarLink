package com.carlink.core.connection

import com.carlink.core.core.Engine
import com.carlink.core.core.Transport
import com.carlink.core.settings.WirelessPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P2pKeepTest {
    private fun applies(armed: Boolean = true, sdk: Int = 29, transport: Transport = Transport.WIRELESS,
                        path: WirelessPath? = WirelessPath.WIFI_DIRECT, self: Boolean = false) =
        P2pKeep.applies(armed, sdk, transport, path, self)

    @Test fun appliesOnlyToWifiDirectOnApi29Up() {
        assertTrue(applies())
        assertTrue(applies(sdk = 33))
        assertFalse(applies(armed = false))
        assertFalse(applies(sdk = 28))
        assertFalse(applies(transport = Transport.USB))
        assertFalse(applies(path = WirelessPath.CAR_HOTSPOT))
        assertFalse(applies(path = WirelessPath.SAME_WIFI))
        assertFalse(applies(self = true))
    }

    @Test fun aStopKeepsTheGroupUnlessTheDriverLeftOrTheNetworkIsInDoubt() {
        assertTrue(P2pKeep.keepsOnStop(applies = true, driver = false, networkSuspect = false))
        assertFalse(P2pKeep.keepsOnStop(applies = true, driver = true, networkSuspect = false))
        assertFalse(P2pKeep.keepsOnStop(applies = true, driver = false, networkSuspect = true))
        assertFalse(P2pKeep.keepsOnStop(applies = false, driver = false, networkSuspect = false))
    }

    @Test fun aRetryReusesTheGroupOnlyWhileItIsUp() {
        assertTrue(P2pKeep.redialsWithoutRebuild(applies = true, groupKept = true, networkSuspect = false))
        assertFalse(P2pKeep.redialsWithoutRebuild(applies = true, groupKept = false, networkSuspect = false))
        assertFalse(P2pKeep.redialsWithoutRebuild(applies = true, groupKept = true, networkSuspect = true))
        assertFalse(P2pKeep.redialsWithoutRebuild(applies = false, groupKept = true, networkSuspect = false))
    }

    @Test fun theFixedChannelIsAskedOnlyWithoutAJoinedStation() {
        assertEquals(5180, P2pKeep.fixedFrequency(armed = true, sdk = 29, stationConnected = false))
        assertEquals("a joined station keeps its own channel", 0, P2pKeep.fixedFrequency(true, 29, stationConnected = true))
        assertEquals(0, P2pKeep.fixedFrequency(armed = false, sdk = 29, stationConnected = false))
        assertEquals("API 28 has no band control", 0, P2pKeep.fixedFrequency(true, 28, false))
    }

    @Test fun theGroupExpiresAfterTenMinutes() {
        assertFalse(P2pKeep.expired(keptSince = 0, now = P2pKeep.IDLE_MILLIS - 1))
        assertTrue(P2pKeep.expired(keptSince = 0, now = P2pKeep.IDLE_MILLIS))
    }

    @Test fun aStartClearsAGroupItDoesNotReuse() {
        assertFalse(P2pKeep.mustReleaseFor(null, Engine.CARPLAY, true))
        assertFalse(P2pKeep.mustReleaseFor(Engine.CARPLAY, Engine.CARPLAY, reusesWifiDirect = true))
        assertTrue(P2pKeep.mustReleaseFor(Engine.CARPLAY, Engine.CARPLAY, reusesWifiDirect = false))
        assertTrue(P2pKeep.mustReleaseFor(Engine.CARPLAY, Engine.ANDROID_AUTO, reusesWifiDirect = true))
    }

    @Test fun theLineCarriesFieldsAndNoSecrets() {
        assertEquals("PERF p2pkeep event=kept engine=carplay reason=session-ended",
            P2pKeep.line("kept", Engine.CARPLAY, "reason" to "session-ended"))
        assertEquals("5GHz", P2pKeep.band(5180))
        assertEquals("2.4GHz", P2pKeep.band(2437))
        assertEquals("unknown", P2pKeep.band(0))
    }
}
