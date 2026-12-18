package com.carlink.app.ui.home

import com.carlink.core.core.LinkProblem
import com.carlink.core.settings.WirelessPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's decisions that need no screen. */
class HomeFlowTest {
    @Test fun wifiMismatchNeedsBothNamesAndTheyMustDiffer() {
        fun net(joined: String?, saved: String) = com.carlink.app.ui.NetworkPreview(WirelessPath.SAME_WIFI, null, joined, saved)
        assertEquals("WPA2-Net" to "Home", wifiMismatch(net("WPA2-Net", "Home")))
        assertEquals("quotes and spaces trimmed", "WPA2-Net" to "Home", wifiMismatch(net(" WPA2-Net ", "Home ")))
        assertEquals("no Location, no name", null, wifiMismatch(net(null, "Home")))
        assertEquals(null, wifiMismatch(net("<unknown ssid>", "Home")))
        assertEquals("nothing saved", null, wifiMismatch(net("WPA2-Net", "")))
        assertEquals("same network", null, wifiMismatch(net("Home", "Home")))
        assertEquals(null, wifiMismatch(null))
    }

    @Test fun theHeroGetsTheFixAndTryAgainThePanelTheRest() {
        val (hero, panel) = splitFailureActions(failureActions(LinkProblem.CAR_HOTSPOT_OFF, WirelessPath.CAR_HOTSPOT,
            wifiDirectHere = true, canRepair = false))
        assertEquals(listOf(FailureAction.ONE_TAP_FIX, FailureAction.RETRY, FailureAction.DISMISS), hero)
        assertEquals(listOf(FailureAction.USE_DIRECT, FailureAction.DIAGNOSTICS), panel)
        // Nothing is lost between the two, and Diagnostics is always in the panel.
        LinkProblem.entries.forEach { problem ->
            listOf(true, false).forEach { repair ->
                val all = failureActions(problem, WirelessPath.WIFI_DIRECT, true, repair)
                val (h, p) = splitFailureActions(all)
                assertTrue(problem.name, h.size in 2..3 && h.last() == FailureAction.DISMISS && FailureAction.DISMISS !in p && (h + p).toSet() == all.toSet() && FailureAction.DIAGNOSTICS in p)
            }
        }
    }
}
