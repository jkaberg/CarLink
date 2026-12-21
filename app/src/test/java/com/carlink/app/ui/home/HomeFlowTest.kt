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

    @Test fun moreCardsGetNarrowerThenTheRowScrolls() {
        val sizes = com.carlink.app.ui.flow.flowSizesFor(com.carlink.app.ui.theme.UiProfile.CAR)
        fun layout(count: Int, width: Int = 1440, height: Int = 810) =
            cardLayout(androidx.compose.ui.unit.Dp(width.toFloat()), androidx.compose.ui.unit.Dp(height.toFloat()), sizes, car = true, count = count)
        assertEquals(420f, layout(2)!!.width.value, 0.5f)
        assertTrue(layout(2)!!.roomToAdd)
        for (count in 1..4) assertTrue("$count phones", layout(count)!!.fits)
        assertTrue("4 phones take the Add card's place", !layout(4)!!.roomToAdd)
        for (count in 5..8) with(layout(count)!!) {
            assertTrue("$count phones scroll", !fits)
            val seen = (1440f - start.value) / (width + gap).value
            assertTrue("four phones and part of the next show, not $seen", seen > 4.2f && seen < 4.6f)
        }
        val five = layout(5)!!
        val window = androidx.compose.ui.unit.Dp(1440f)
        assertEquals("a phone that shows does not move the shelf", 0f, five.scrollFor(3, window).start.value, 0f)
        assertTrue("the fifth does", five.scrollFor(4, window).start.value > 0f)
        assertEquals("upright: rows", null, layout(2, 600, 900))
    }

    @Test fun theLogoFillsStepByStepAndNeverPromisesMoreThanWasReached() {
        val fill = FillLevel(1)
        val called = fill.at(1_000, 1)
        var now = 1_000L
        fun run(millis: Long, step: Int, silent: Boolean = false): Float {
            var level = 0f
            repeat((millis / 16).toInt()) { now += 16; level = fill.at(now, step, silent) }
            return level
        }
        val waiting = run(60_000, 1)
        assertTrue("creeps while the phone is called", waiting > called)
        assertTrue("but stays low", waiting < 0.31f)
        assertEquals("not answering: back to the bottom", 0.12f, run(5_000, 1, silent = true), 0.01f)
        val answered = run(2_000, 2)
        assertTrue("half once it answered: $answered", answered in 0.45f..0.62f)
        val joining = run(2_000, 3)
        assertTrue("three quarters: $joining", joining in 0.7f..0.82f)
        assertTrue(run(60_000, 4) in 0.9f..1f)
        // Android Auto's window opens in the middle of a step and carries on from there.
        assertEquals(FillLevel.target(3, 4_000), FillLevel(3, since = 1_000).at(5_000, 3), 0.001f)
    }

    @Test fun theSessionsPhoneIsFoundByAddressThenByName() {
        fun phone(address: String) = com.carlink.core.detect.PairedPhone(address, "iPhone", com.carlink.core.core.PhoneKind.IPHONE, false)
        val wireless = com.carlink.core.core.LinkState(phoneName = "iPhone", phoneAddress = "aa:01")
        assertTrue(sessionPhone(wireless, phone("AA:01")))
        assertTrue("two phones called iPhone", !sessionPhone(wireless, phone("AA:02")))
        assertTrue("a cable has no address", sessionPhone(wireless.copy(phoneAddress = null), phone("AA:02")))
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
