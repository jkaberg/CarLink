package com.carlink.core.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionSummaryTest {
    private fun facts(ping: SessionSummary.Ping? = null, windows: Int = 10, ttff: Long = 4200) = SessionSummary.Facts(
        engine = "android_auto", transport = "wireless", path = "wifi_direct", wallMs = 3_605_000, end = "phone-left",
        ttffMs = ttff, videoSeconds = 3590.4, fpsP50 = 57.6, fed = 200_000, dropped = 400, skipped = 3, recoveries = 1,
        badWindows = 2, windows = windows, underruns = 2, audioSeconds = 3000, ping = ping, picture = "60 fps, 1080p", safe = "off",
        audio = "8x", expSession = 7, exp = "exp=a=on(default),b=off(gated)")

    @Test fun oneLineWithEveryField() {
        val line = SessionSummary.format(facts(SessionSummary.Ping(11, 40, 210, 3500, 4, 1, 0)))
        assertEquals("PERF session android_auto transport=wireless path=wifi_direct dur-s=3605 end=phone-left ttff-ms=4200 " +
            "video-s=3590 fps-p50=58 fed=200000 dropped=400 lost-pct=0.20 skipped=3 recoveries=1 bad-windows=2/10 underruns=2 " +
            "audio-s=3000 ping-rtt-p50=11 ping-rtt-p95=40 ping-rtt-max=210 ping-unanswered=4 ping-would-timeout=1 ping-timeouts=0 " +
            "picture=60_fps,_1080p safe-picture=off audio-buffer=8x exp-session=7 exp=a=on(default),b=off(gated)", line)
        assertTrue(!line.contains('\n'))
    }

    @Test fun whatWasNotMeasuredIsADash() {
        val line = SessionSummary.format(facts(ping = null, windows = 0, ttff = -1))
        assertTrue(line, line.contains("ttff-ms=- "))
        assertTrue(line, line.contains("fed=- dropped=- lost-pct=- "))
        assertTrue(line, line.contains("ping-rtt-p50=- ping-rtt-p95=- ping-rtt-max=- ping-unanswered=- "))
    }

    @Test fun rttHistogramGivesNearestRankPercentiles() {
        val h = SessionSummary.RttHistogram()
        assertNull(h.summary())
        for (i in 1..100) h.add(i.toLong())
        h.add(5000)
        h.window(unansweredPings = 2, wouldTimeoutWindows = 1, firedTeardowns = 0)
        val p = h.summary()!!
        assertEquals(51, p.p50); assertEquals(96, p.p95); assertEquals(5000, p.max)
        assertEquals(101, p.answered); assertEquals(2, p.unanswered); assertEquals(1, p.wouldTimeout)
        h.clear(); assertNull(h.summary())
    }

    @Test fun seriesMedian() {
        val s = SessionSummary.Series(2)
        assertEquals(-1.0, s.percentile(50), 0.0)
        listOf(60.0, 30.0, 59.0, 58.0, 61.0).forEach(s::add)
        assertEquals(59.0, s.percentile(50), 0.0)
        s.clear(); assertEquals(0, s.count())
    }

    @Test fun androidAutoSideRoundTrips() {
        val ping = SessionSummary.Ping(12, 55, 300, 3000, 3, 1, 1)
        val text = "ms=1000;w=2;" + SessionSummary.encodeAa(57.5, 5100, ping, 1, 600, 4)
        val m = SessionSummary.decodeAa(text)
        assertEquals("57.5", m["fps"]); assertEquals("5100", m["ttff"]); assertEquals("4", m["abuf"])
        val back = SessionSummary.pingOf(m)!!
        assertEquals(12, back.p50); assertEquals(300, back.max); assertEquals(1, back.fired); assertEquals(3, back.unanswered)
        assertNull(SessionSummary.pingOf(SessionSummary.decodeAa(SessionSummary.encodeAa(30.0, -1, null, 0, 0, null))))
    }
}
