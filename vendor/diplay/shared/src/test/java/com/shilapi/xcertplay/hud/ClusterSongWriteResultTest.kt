package com.shilapi.xcertplay.hud

import org.junit.Assert.*
import org.junit.Test

class ClusterSongWriteResultTest {
    private fun card(source: Int?, state: Int?, text: Int?) = listOf("source" to source, "state" to state, "text" to text)

    @Test fun acceptsCompleteNormalAndObservedVendorWrites() {
        assertTrue(ClusterSongWriteResult.accepted(card(0, 0, 0)))
        assertTrue(ClusterSongWriteResult.accepted(card(-2147482648, -2147482648, -2147482648)))
        assertTrue(ClusterSongWriteResult.accepted(card(0, -2147482648, 0)))
    }

    @Test fun clearRequiresTheStateResultWithoutPretendingTheOtherFieldsWereWritten() {
        assertTrue(ClusterSongWriteResult.accepted(listOf("state" to 0), clearing = true))
        assertTrue(ClusterSongWriteResult.accepted(listOf("state" to -2147482648), clearing = true))
        assertFalse(ClusterSongWriteResult.accepted(listOf("state" to 0)))
        assertFalse(ClusterSongWriteResult.accepted(card(0, 0, 0), clearing = true))
    }

    @Test fun missingOrRefusedWritesDoNotCacheAnUnwrittenSong() {
        assertFalse(ClusterSongWriteResult.accepted(emptyList()))
        assertFalse(ClusterSongWriteResult.accepted(card(0, 0, null)))
        assertFalse(ClusterSongWriteResult.accepted(card(0, -1, 0)))
        assertFalse(ClusterSongWriteResult.accepted(card(0, 0, -2147482647)))
    }
}
