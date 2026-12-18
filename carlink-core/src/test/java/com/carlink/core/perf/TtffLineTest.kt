package com.carlink.core.perf

import org.junit.Assert.assertEquals
import org.junit.Test

class TtffLineTest {
    @Test fun stepsAreMillisecondsSinceTheTriggerAndMissingOnesAreDashes() {
        val line = TtffLine.format("carplay", listOf("transport" to "wireless", "case" to ""), 1_000L,
            listOf("host" to 1_250L, "tcp" to 0L, "render" to 4_000L, "early" to 900L))
        assertEquals("PERF ttff carplay transport=wireless case=- host-ms=250 tcp-ms=- render-ms=3000 early-ms=-", line)
    }
}
