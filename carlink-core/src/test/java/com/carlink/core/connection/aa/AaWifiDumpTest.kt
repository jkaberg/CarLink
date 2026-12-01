package com.carlink.core.connection.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The samples are built from the AOSP android-10.0.0_r47 sources (SoftApManager.dump,
 * WifiInfo.toString), not captured from a car: they have NOT been checked against a real BYD's output.
 */
class AaWifiDumpTest {
    private val running = """
        --Dump of SoftApManager--
        mIfaceIsUp: true
        mApConfig.apBand: 1
        mNumAssociatedStations: 1
        mReportedFrequency: 5180
        mReportedBandwidth: 2
        mWifiInfo SSID: "Home", BSSID: aa:bb, MAC: 02:00, Supplicant state: COMPLETED, RSSI: -55, Link speed: 72Mbps, Frequency: 2437MHz, Net ID: 3, Metered hint: false, score: 60
    """.trimIndent()

    @Test fun anApRunningOn5GhzAndAStationOn24() {
        val d = WifiDump.parse(running)
        assertTrue(d.apSection)
        assertEquals(ApBandKnown.GHZ_5, d.apBand)
        assertEquals(5180, d.apMhz)
        assertEquals(2, d.apBandwidth)
        assertEquals(1, d.apClients)
        assertEquals(true, d.apIfaceUp)
        assertEquals("COMPLETED", d.stationState)
        assertEquals(2437, d.stationMhz)
    }

    @Test fun anApOn24Ghz() {
        assertEquals(ApBandKnown.GHZ_2_4, WifiDump.parse("--Dump of SoftApManager--\nmApConfig.apBand: 0\nmReportedFrequency: 2437").apBand)
    }

    @Test fun noApConfigAndNoFrequencyYetAreUnknown() {
        val d = WifiDump.parse("--Dump of SoftApManager--\nmApConfig: null\nmReportedFrequency: -1\nmReportedBandwidth: -1")
        assertEquals(ApBandKnown.UNKNOWN, d.apBand)
        assertNull(d.apMhz)
        assertNull(d.apBandwidth)
    }

    @Test fun noApManagerAtAllAndGarbageAreUnknown() {
        for (text in listOf("", "nothing useful", "Supplicant state: \nFrequency: MHz")) {
            val d = WifiDump.parse(text)
            assertFalse(d.apSection)
            assertEquals(ApBandKnown.UNKNOWN, d.apBand)
            assertNull(d.apMhz)
            assertNull(d.stationMhz)
        }
    }

    @Test fun theTokenNeverCarriesANameOrAddress() {
        val token = WifiDump.parse(running).token()
        assertFalse(token.contains("Home") || token.contains("aa:bb"))
        assertTrue(token, token.startsWith("apBand=5ghz") || token.startsWith("apBand="))
    }
}
