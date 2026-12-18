package com.carlink.core.connection.aa

import com.carlink.core.connection.aa.AaCarHotspotPolicy.Inputs
import com.carlink.core.core.Engine
import com.carlink.core.settings.ConnectionMethod
import com.carlink.core.settings.WirelessPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AaCarHotspotPolicyTest {
    private val base = Inputs(
        experimentOn = true, byd = true, engine = Engine.ANDROID_AUTO, method = ConnectionMethod.AUTOMATIC,
        credentialsKnown = true, hotspotOn = true, canStart = false, band = ApBandKnown.UNKNOWN, radio5Ghz = true,
    )

    private fun why(i: Inputs) = AaCarHotspotPolicy.decide(i).why

    @Test fun aRunningHotspotWithAnUnreadableBandIsTriedAndSaysSo() {
        val d = AaCarHotspotPolicy.decide(base)
        assertTrue(d.first)
        assertEquals("ap-on-band-unknown", d.why)
    }

    @Test fun anOffHotspotIsTriedOnlyWhenCarLinkMayStartIt() {
        assertEquals("ap-off-cannot-start", why(base.copy(hotspotOn = false)))
        assertEquals("will-start-band-unknown", why(base.copy(hotspotOn = false, canStart = true)))
        // Pre-flight starts tethering only for an AP known to be off, so "unknown" is not tried.
        assertEquals("ap-state-unknown", why(base.copy(hotspotOn = null, canStart = true)))
        assertEquals("ap-state-unknown", why(base.copy(hotspotOn = null, canStart = false)))
    }

    @Test fun aKnown24GhzApIsNeverFirstButFiveGhzAndAnyAre() {
        assertEquals("ap-on-2.4ghz", why(base.copy(band = ApBandKnown.GHZ_2_4)))
        assertTrue(AaCarHotspotPolicy.decide(base.copy(band = ApBandKnown.GHZ_5)).first)
        assertTrue(AaCarHotspotPolicy.decide(base.copy(band = ApBandKnown.ANY)).first)
    }

    @Test fun theGatesComeInOrderAndEachOneSaysWhy() {
        assertEquals("experiment-off", why(base.copy(experimentOn = false)))
        assertEquals("not-android-auto", why(base.copy(engine = Engine.CARPLAY)))
        assertEquals("not-byd", why(base.copy(byd = false)))
        assertEquals("method-not-automatic", why(base.copy(method = ConnectionMethod.WIFI_DIRECT)))
        assertEquals("no-credentials", why(base.copy(credentialsKnown = false)))
        assertEquals("radio-lacks-5ghz", why(base.copy(radio5Ghz = false)))
        // A radio that cannot say is let through.
        assertTrue(AaCarHotspotPolicy.decide(base.copy(radio5Ghz = null)).first)
    }

    @Test fun aTrialHotspotSuccessIsNotRememberedAsLastWorking() {
        assertFalse(AaCarHotspotPolicy.remembersPath(Engine.ANDROID_AUTO, WirelessPath.CAR_HOTSPOT, trialActive = true))
        assertTrue(AaCarHotspotPolicy.remembersPath(Engine.ANDROID_AUTO, WirelessPath.CAR_HOTSPOT, trialActive = false))
        assertTrue(AaCarHotspotPolicy.remembersPath(Engine.ANDROID_AUTO, WirelessPath.WIFI_DIRECT, trialActive = true))
        assertTrue(AaCarHotspotPolicy.remembersPath(Engine.CARPLAY, WirelessPath.CAR_HOTSPOT, trialActive = true))
    }

    @Test fun legacyApBandValues() {
        assertEquals(ApBandKnown.GHZ_2_4, ApBandKnown.fromLegacy(0))
        assertEquals(ApBandKnown.GHZ_5, ApBandKnown.fromLegacy(1))
        assertEquals(ApBandKnown.ANY, ApBandKnown.fromLegacy(-1))
        assertEquals(ApBandKnown.UNKNOWN, ApBandKnown.fromLegacy(null))
        assertEquals(ApBandKnown.UNKNOWN, ApBandKnown.fromLegacy(7))
    }

    @Test fun softApBandMask() {
        assertEquals(ApBandKnown.GHZ_2_4, ApBandKnown.fromSoftAp(1))
        assertEquals(ApBandKnown.GHZ_5, ApBandKnown.fromSoftAp(2))
        assertEquals(ApBandKnown.ANY, ApBandKnown.fromSoftAp(3)) // 2.4 and 5: the radio may take 2.4
        assertEquals(ApBandKnown.GHZ_5, ApBandKnown.fromSoftAp(6)) // 5 and 6 GHz
        assertEquals(ApBandKnown.UNKNOWN, ApBandKnown.fromSoftAp(null))
        assertEquals(ApBandKnown.UNKNOWN, ApBandKnown.fromSoftAp(0))
    }

    @Test fun theWindowCountsAndResetsEachLine() {
        val w = AaHotspotWindow()
        assertTrue(w.isEmpty)
        w.add(true, StationState(1, 2437))
        w.add(true, StationState(1, 2437))
        w.add(true, StationState(0, 0)) // the station dropped
        w.add(false, StationState(0, 0)) // and the AP went down
        assertFalse(w.isEmpty)
        assertEquals("n=4 apDown=1 stationUp=2 stationChanges=1 stationMhz=0", w.drain())
        assertTrue(w.isEmpty)
        w.add(null, StationState(1, 5180)) // the station came back: a change across the window edge
        assertEquals("n=1 apDown=0 stationUp=1 stationChanges=1 stationMhz=5180", w.drain())
    }

    @Test fun stationTokenShowsNetworksAndFrequency() {
        assertEquals("1@2437", StationState(1, 2437).token())
        assertEquals("0@-", StationState(0, 0).token())
    }
}
