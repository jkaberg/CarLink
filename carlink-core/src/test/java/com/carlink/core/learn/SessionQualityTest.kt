package com.carlink.core.learn

import com.carlink.core.learn.SessionQuality.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionQualityTest {
    private fun aa(q: SessionQuality, windows: Int, fed: Long = 150, dropped: Long = 0, wait: Long = 0) =
        repeat(windows) { q.addAndroidAutoWindow(5000, fed, fed, dropped, 0, wait) }

    @Test fun shortSessionsProveNothing() {
        val q = SessionQuality(); aa(q, 10, dropped = 100)
        assertEquals(Kind.NEUTRAL, q.verdict().kind)
    }

    @Test fun fiveCleanMinutesAreClean() {
        val q = SessionQuality(); aa(q, 60)
        assertEquals(Kind.CLEAN, q.verdict().kind)
    }

    @Test fun threePercentDroppedOverFiveMinutesIsBad() {
        val q = SessionQuality(); aa(q, 60, dropped = 5) // 3.3 %, and 5 frames a window
        assertEquals(Kind.BAD, q.verdict().kind)
    }

    @Test fun aSevereSessionCountsAfterNinetySecondsButAMildOneNeedsFive() {
        val severe = SessionQuality(); aa(severe, 20, dropped = 30)
        assertEquals(Kind.BAD, severe.verdict().kind)
        val mild = SessionQuality(); aa(mild, 20, dropped = 4) // 2.7 %, 100 s
        assertEquals(Kind.NEUTRAL, mild.verdict().kind)
    }

    @Test fun waitingForTheDecoderMakesAWindowBad() {
        val q = SessionQuality(); aa(q, 60, wait = 1500)
        assertEquals(Kind.BAD, q.verdict().kind)
    }

    @Test fun carPlayHealthyDecoderAt60fpsIsNotBadEvenWithTwoFramesOfPipeline() {
        val q = SessionQuality(60)
        repeat(60) { q.addCarPlayWindow(5.0, 58.0, 58.0, 30, 0) } // 30 ms p90 = 1.8 intervals
        assertEquals(Kind.CLEAN, q.verdict().kind)
    }

    @Test fun carPlayShowingLittleOfWhatArrivesIsBad() {
        val q = SessionQuality(30)
        repeat(60) { q.addCarPlayWindow(5.0, 29.0, 15.0, 40, 0) }
        assertEquals(Kind.BAD, q.verdict().kind)
    }

    @Test fun totalsSurviveTheProcessBoundary() {
        val q = SessionQuality(); aa(q, 60, dropped = 5)
        assertEquals(q.verdict().kind, SessionQuality.decode(30, q.encode()).verdict().kind)
        assertEquals(Kind.NEUTRAL, SessionQuality.decode(30, null).verdict().kind)
        assertEquals(Kind.NEUTRAL, SessionQuality.decode(30, "nonsense").verdict().kind)
    }
}
