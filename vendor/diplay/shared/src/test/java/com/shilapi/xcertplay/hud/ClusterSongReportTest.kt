package com.shilapi.xcertplay.hud

import org.junit.Assert.assertEquals
import org.junit.Test

/** #1110: the report had no dashboard song settings, gate, SDK state or write result. */
class ClusterSongReportTest {
    @Test fun theLineCarriesSettingsGateSdkAndTheLastWrite() {
        assertEquals(
            "Dashboard song: clusterSong=true clusterSongGate=true clusterSongOnChange=false; " +
                "since app start: gate=opened, back to CarPlay sdk=ready lastWrite=rejected (source=0 state=0 text=-1) 12s ago " +
                "writes accepted=3 rejected=1 unanswered=0",
            ClusterSongReport.line(clusterSong = true, clusterSongGate = true, clusterSongOnChange = false,
                gate = "opened, back to CarPlay", sdk = "ready",
                lastWrite = "rejected (source=0 state=0 text=-1)", lastWriteAgeSeconds = 12,
                accepted = 3, rejected = 1, unanswered = 0),
        )
        assertEquals(
            "Dashboard song: clusterSong=false clusterSongGate=false clusterSongOnChange=false; " +
                "since app start: gate=off sdk=untried lastWrite=none writes accepted=0 rejected=0 unanswered=0",
            ClusterSongReport.line(false, false, false, "not tried", "untried", "none", null, 0, 0, 0),
        )
    }

    @Test fun aRejectedWriteKeepsNamesAndNumbers() {
        assertEquals("source=0 state=-1 text=none",
            ClusterSongWriteResult.summary(listOf("source" to 0, "state" to -1, "text" to null)))
    }
}
