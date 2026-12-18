package com.andrerinas.openheadunit.decoder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// CarLink: new file (docs/VENDOR_CHANGES.md).
class NewestPicturePacerTest {
    private val refresh = 16_666_666L
    private val start = 1_000_000_000L

    @Test fun aSteadyStreamIsShownAtOnce() {
        val p = NewestPicturePacer(60f)
        repeat(100) {
            val now = start + it * 33_333_333L
            assertEquals(now, p.showAt(now))
            assertFalse(p.replaced)
        }
    }

    @Test fun twoTogetherBothShow() {
        val p = NewestPicturePacer(60f)
        assertEquals(start, p.showAt(start))
        assertEquals(start + refresh, p.showAt(start))
        assertFalse(p.replaced)
    }

    @Test fun aBurstEndsOneRefreshLaterOnItsNewestFrame() {
        val p = NewestPicturePacer(60f)
        val shown = List(5) { p.showAt(start + it) to p.replaced }
        assertEquals(start, shown[0].first)
        shown.drop(1).forEachIndexed { i, (at, replaced) ->
            assertTrue("$at", at <= start + i + 1 + refresh)
            assertEquals("frame ${i + 1}", i > 0, replaced)
        }
        // Nothing is left to catch up with afterwards.
        assertEquals(start + 50_000_000L, p.showAt(start + 50_000_000L))
    }

    @Test fun aFullRateStreamWithJitterLosesNothing() {
        val p = NewestPicturePacer(60f)
        var dropped = 0
        repeat(600) {
            val now = start + it * refresh + (if (it % 2 == 0) 4_000_000L else 0L)
            assertTrue(p.showAt(now) - now <= refresh)
            if (p.replaced) dropped++
        }
        assertEquals(0, dropped)
    }

    @Test fun anUnknownRefreshRateFallsBackTo60() {
        val p = NewestPicturePacer(Float.NaN)
        p.showAt(start)
        assertEquals(start + refresh, p.showAt(start))
    }
}
