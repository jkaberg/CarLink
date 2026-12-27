package com.carlink.core.connection.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AaAmbientRhythmTest {
    private var enabled = true
    private val playing = mutableListOf<Boolean>()
    private val sent = mutableListOf<IntArray>()
    private var clock = 0L
    private val rhythm = AaAmbientRhythm({ enabled }, { playing += it }, { sent += it }, { clock })

    /** 40 ms of a 200 Hz tone, 48 kHz stereo 16-bit. */
    private fun tone(): ByteArray {
        val frames = 1920
        val out = ByteArray(frames * 4)
        for (i in 0 until frames) {
            val v = (Math.sin(2 * Math.PI * 200 * i / 48_000.0) * 12_000).toInt()
            for (c in 0 until 2) {
                out[i * 4 + c * 2] = v.toByte()
                out[i * 4 + c * 2 + 1] = (v shr 8).toByte()
            }
        }
        return out
    }

    @Test fun runsOnlyWhileTheSwitchIsOnAndMusicPlays() {
        enabled = false
        rhythm.onPlaying(true)
        assertEquals(emptyList<Boolean>(), playing)
        enabled = true
        rhythm.onSettingChanged()
        rhythm.onPlaying(true)
        rhythm.onPlaying(false)
        assertEquals("one start, one stop, no repeats", listOf(true, false), playing)
    }

    @Test fun switchingOffStopsAtOnce() {
        rhythm.onPlaying(true)
        enabled = false
        rhythm.onSettingChanged()
        assertEquals(listOf(true, false), playing)
    }

    @Test fun sessionEndStopsTheRhythm() {
        rhythm.onPlaying(true)
        rhythm.onSessionEnded()
        assertEquals(listOf(true, false), playing)
    }

    @Test fun bandsGoOutOnlyWhileRunningAndAtMostEvery90Ms() {
        val pcm = tone()
        rhythm.onMediaPcm(pcm, pcm.size)
        assertTrue("nothing while stopped", sent.isEmpty())
        rhythm.onPlaying(true)
        clock = 1_000
        repeat(5) { rhythm.onMediaPcm(pcm, pcm.size) } // the same moment: one send
        assertEquals(1, sent.size)
        clock += AaAmbientRhythm.BAND_INTERVAL_MILLIS
        rhythm.onMediaPcm(pcm, pcm.size)
        assertEquals(2, sent.size)
        val bands = sent.last()
        assertEquals(16, bands.size)
        assertTrue("valid car bands", bands.all { it in 1..15 })
        assertEquals("the 200 Hz band leads", 15, bands[3])
    }
}
