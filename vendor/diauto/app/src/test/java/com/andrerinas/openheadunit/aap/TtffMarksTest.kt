package com.andrerinas.openheadunit.aap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// CarLink: the PERF ttff line.
class TtffMarksTest {
    @Test fun lineIsMillisecondsSinceTheTriggerWithDashesForMissingSteps() {
        val line = TtffMarks.format(1_000L, "bt", "wireless", "warm", sortedMapOf("group" to "kept"),
            listOf("start-cmd" to 1_040L, "svc" to 0L, "render" to 3_500L))
        assertEquals("PERF ttff aa transport=wireless trig=bt aa=warm group=kept total-ms=2500 start-cmd-ms=40 svc-ms=- render-ms=2500", line)
    }

    @Test fun noRenderMeansNoTotal() {
        val line = TtffMarks.format(1_000L, "", "usb", "cold", emptyMap(), listOf("render" to 0L))
        assertTrue(line, line.contains("total-ms=-1"))
        assertTrue(line, line.contains("trig=-"))
    }

    @Test fun aStepFromBeforeTheTriggerIsAdash() {
        val line = TtffMarks.format(5_000L, "x", "usb", "warm", emptyMap(), listOf("tcp" to 4_000L, "render" to 6_000L))
        assertTrue(line, line.contains("tcp-ms=-") && line.contains("render-ms=1000"))
    }

    @Test fun aNewSessionDoesNotSeeTheLastOnesStampsOrNotes() {
        TtffMarks.begin(100L, "bt", "wireless", "wifidirect", now = 150L)
        TtffMarks.mark(TtffMarks.Step.TCP, 400L)
        TtffMarks.note("group", "kept")
        assertTrue(TtffMarks.stamped(TtffMarks.Step.TCP))
        TtffMarks.begin(900L, "home", "wireless", null, now = 950L)
        assertFalse(TtffMarks.stamped(TtffMarks.Step.TCP))
        assertEquals(null, TtffMarks.noteOf("group"))
        assertTrue(TtffMarks.stamped(TtffMarks.Step.START_CMD))
    }

    @Test fun aStepIsStampedOnlyTheFirstTime() {
        TtffMarks.begin(100L, "bt", "wireless", null, now = 100L)
        TtffMarks.mark(TtffMarks.Step.JOINED, 300L)
        TtffMarks.mark(TtffMarks.Step.JOINED, 900L)
        assertTrue(TtffMarks.stamped(TtffMarks.Step.JOINED))
    }

    @Test fun timelinePhasesMapToSteps() {
        assertEquals(TtffMarks.Step.TYPE3, TtffMarks.stepOf(WirelessTimeline.Phase.WIFI_INFO_RESPONSE))
        assertEquals(null, TtffMarks.stepOf(WirelessTimeline.Phase.FIRST_FRAME))
    }
}
