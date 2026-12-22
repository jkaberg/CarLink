package com.carlink.core.perf

import com.shilapi.xcertplay.media.HostPerf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** CarLink's experiment keys and the engine's are the same strings, and the registry lists each. */
class PerfCarPlayKeysTest {
    @Test fun engineKeysMatchTheRegistry() {
        assertEquals(HostPerf.KEEPALIVE, Perf.CP_KEEPALIVE)
        assertEquals(HostPerf.AUDIO_LATENCY, Perf.CP_AUDIO_LATENCY)
        assertEquals(HostPerf.SCREEN_SOCKET, Perf.CP_SCREEN_SOCKET)
        assertEquals(HostPerf.VIDEO_FLUSH, Perf.CP_VIDEO_FLUSH)
        assertEquals(HostPerf.VIDEO_OUTPUT_THREAD, Perf.CP_VIDEO_OUTPUT_THREAD)
    }

    @Test fun everyCarPlayKeyIsRegisteredAndBydsOnesAreOn() {
        val keys = Perf.EXPERIMENTS.map { it.key }
        assertTrue(keys.containsAll(listOf(Perf.CP_AUDIO_LATENCY, Perf.CP_KEEPALIVE, Perf.CP_SCREEN_SOCKET, Perf.CP_VIDEO_FLUSH, Perf.CP_VIDEO_OUTPUT_THREAD)))
        val on = Perf.EXPERIMENTS.filter { it.defaultOn }.map { it.key }.toSet()
        // BYD's own receivers do these, except aa-gal-1-7 (a port of DiAuto #28); CarLink's own ideas (and the car hotspot, as Wi-Fi Direct is the path) stay off.
        assertEquals(setOf(Perf.AA_AAC_MEDIA_AUDIO, Perf.AA_ACK_AFTER_DECODE, Perf.AA_ACK_BUDGET, Perf.AA_GAL_1_7, Perf.AA_PING_FAILFAST, Perf.AA_QUICK_RECONNECT, Perf.AA_READER_URGENT_AUDIO,
            Perf.AA_SOCKET_BUFFER_64K, Perf.AA_VIDEO_CONFIG_BYD, Perf.AA_WIFI_LOW_LATENCY, Perf.CP_AUDIO_LATENCY, Perf.CP_KEEPALIVE,
            Perf.CP_RECONNECT_LONG, Perf.CP_SCREEN_SOCKET, Perf.CP_SIGNAL_AWARE_DROP, Perf.CP_VIDEO_OUTPUT_THREAD, Perf.P2P_KEEP_GROUP), on)
        assertEquals(keys.sorted(), keys)
    }
}
