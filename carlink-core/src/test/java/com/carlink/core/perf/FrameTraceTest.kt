package com.carlink.core.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTraceTest {
    private val ms = 1_000_000L

    /** One whole frame: phone time [phoneMs], arrives at [arriveMs], shown at [shownMs]. */
    private fun FrameTrace.frame(phoneMs: Long, arriveMs: Long, shownMs: Long?) {
        onMessage(arriveMs * ms, 11, 1000, phoneMs * 1000)
        onFrameComplete(arriveMs * ms)
        onQueued(arriveMs * ms, arriveMs * 1000)
        if (shownMs != null) onRendered(arriveMs * 1000, shownMs * ms) else onSkipped(1)
    }

    private fun run(block: FrameTrace.() -> Unit): List<String> = mutableListOf<String>().also { FrameTrace(it::add).block() }

    @Test fun aSilentPhoneIsBlamedOnThePhone() {
        val lines = run { frame(0, 10, 20); frame(16, 26, 36); frame(400, 410, 420) }
        assertTrue(lines.single(), lines.single().contains("cause=phone"))
    }

    @Test fun framesHeldUpOnTheWayAreBlamedOnTheLink() {
        val lines = run { frame(0, 10, 20); frame(16, 26, 36); frame(33, 343, 353) }
        assertTrue(lines.single(), lines.single().contains("cause=link"))
    }

    @Test fun framesThatArrivedButWereThrownAwayAreBlamedOnTheCar() {
        val lines = run { frame(0, 10, 20); frame(16, 26, null); frame(33, 43, 300) }
        assertTrue(lines.single(), lines.single().contains("cause=car"))
    }

    @Test fun aSteadyStreamHasNoMisses() {
        val lines = run { for (i in 0 until 60) frame(i * 16L, 10 + i * 16L, 20 + i * 16L) }
        assertTrue(lines.toString(), lines.none { it.contains("miss") })
    }

    @Test fun missLinesPerWindowAreCappedButCounted() {
        // 20 gaps of 150 ms inside one 5 s window, then a frame in the next window rolls it.
        val lines = run {
            var t = 0L
            for (i in 0 until 20) { frame(t, 10 + t, 20 + t); t += 150 }
            frame(t + 5000, 10 + t + 5000, 20 + t + 5000)
        }
        assertEquals(lines.toString(), FrameTrace.MAX_MISS_LINES, lines.takeWhile { !it.startsWith("frame window") }.count { it.startsWith("frame miss") })
        assertTrue(lines.toString(), lines.any { it.startsWith("frame window") && it.contains("misses phone=") })
    }

    @Test fun aLongSteadyStreamRecyclesItsFramesAndStaysCorrect() {
        // 10 000 frames (well past the pool and ring sizes): no miss, a window line per 5 s, shown ~ phone.
        val lines = run { for (i in 0 until 10_000) frame(i * 16L, 10 + i * 16L, 20 + i * 16L) }
        assertTrue(lines.none { it.contains("miss ") })
        val windows = lines.filter { it.startsWith("frame window") }
        assertTrue(windows.toString(), windows.size >= 25)
        assertTrue(windows.first(), windows.first().contains("thrown-away=0"))
    }
}
