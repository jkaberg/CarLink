package com.carlink.core.connection.aa

import com.andrerinas.openheadunit.HostIntegration.PhoneCall
import com.andrerinas.openheadunit.HostIntegration.PhoneCall.State
import com.carlink.core.connection.AaDashboardWire
import com.carlink.core.connection.AaDashboardWire.Call
import com.carlink.core.connection.AaDashboardWire.Phase
import com.carlink.core.connection.AaDashboardWire.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AaDashboardFeedTest {
    private val sent = mutableListOf<Pair<String, String>>()
    private var now = 100_000L
    private val feed = AaDashboardFeed({ kind, detail -> sent += kind to detail }, { now }).apply { enabled = true }

    private fun call(state: State, name: String, number: String = "", seconds: Long = 0) = PhoneCall(state, name, number, seconds)
    private fun lastCall() = AaDashboardWire.call(sent.last().second)

    @Test fun `a song is sent once and again when it pauses`() {
        feed.onSong("A=B; C", "Kygo & Æ")
        feed.onPlaying(true)
        feed.onPlaying(true)
        feed.onSong("A=B; C", "Kygo & Æ")
        feed.onPlaying(false)
        assertEquals(listOf(false, true, false).map { Song("A=B; C", "Kygo & Æ", it) }, sent.map { AaDashboardWire.song(it.second) })
    }

    @Test fun `switched off, play and pause send nothing`() {
        feed.onSong("Song", "Artist")
        feed.enabled = false
        feed.onPlaying(true)
        assertEquals(1, sent.size)
    }

    @Test fun `a call rings, is answered and ends, each sent once`() {
        feed.onCalls(listOf(call(State.RINGING, "Kari")))
        feed.onCalls(listOf(call(State.RINGING, "Kari")))
        assertEquals(Call(Phase.RINGING, "Kari", null), lastCall())
        feed.onCalls(listOf(call(State.ACTIVE, "Kari", seconds = 2)))
        now += 1_900
        feed.onCalls(listOf(call(State.ACTIVE, "Kari", seconds = 3)))
        assertEquals(Call(Phase.ACTIVE, "Kari", 98_000), lastCall())
        feed.onCalls(emptyList())
        feed.onCalls(emptyList())
        assertNull(lastCall())
        assertEquals(3, sent.size)
    }

    @Test fun `a second caller rings over the call in progress, a number stands in for a name`() {
        feed.onCalls(listOf(call(State.ACTIVE, "Kari"), call(State.RINGING, "", "12345678")))
        assertEquals(Call(Phase.RINGING, "12345678", null), lastCall())
    }
}
