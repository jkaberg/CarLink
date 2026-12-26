package com.carlink.core.connection.aa

import android.content.SharedPreferences
import android.util.Log
import com.andrerinas.openheadunit.aap.protocol.Channel
import com.carlink.core.voice.VoicePipeline

/**
 * ":aa" process: Enhanced voice on Android Auto's microphone (docs/ENHANCED_VOICE.md). Android Auto carries no
 * calls (they stay on Bluetooth hands-free), so this microphone only feeds the assistant, dictation and voice
 * messages: [VoicePipeline.Mode.ASSISTANT], with echo cancelling against the speech channel (Channel.ID_AU1:
 * assistant answers and navigation prompts, 16 kHz mono like the microphone's default rate).
 *
 * One pipeline per microphone session: a read after a gap of [GAP_NANOS] starts a fresh one. The far end is queued
 * only while the microphone is reading, so a pause never leaves stale speech in the queue for the next session.
 * Music (Channel.ID_AUD) is not a reference: Android Auto pauses or ducks it while the microphone is open.
 */
internal object AaVoice {
    private const val TAG = "CarLink-Voice"
    private const val GAP_NANOS = 1_000_000_000L
    private const val RENDER_WINDOW_NANOS = 150_000_000L
    /** DiAuto's microphone rate preference (Settings.micSampleRate) and the speech channel's fixed rate. */
    private const val MIC_RATE_KEY = "mic-sample-rate"
    private const val SPEECH_RATE = 16_000

    @Volatile private var pipeline: VoicePipeline? = null
    @Volatile private var lastMicNanos = 0L
    @Volatile private var failedRate = 0

    /** From HostIntegration.microphonePcm, on DiAuto's microphone thread: [length] bytes of PCM16 mono in place. */
    fun onMicrophone(prefs: SharedPreferences, data: ByteArray, length: Int) {
        if (!prefs.getBoolean(AaSessionSettings.ENHANCED_VOICE_KEY, false)) {
            release()
            return
        }
        val now = System.nanoTime()
        var current = pipeline
        if (current != null && now - lastMicNanos > GAP_NANOS) {
            release()
            current = null
        }
        lastMicNanos = now
        if (current == null) {
            val rate = prefs.getInt(MIC_RATE_KEY, SPEECH_RATE)
            if (rate == failedRate) return
            current = VoicePipeline.create(rate, VoicePipeline.Mode.ASSISTANT)
            if (current == null) {
                failedRate = rate
                Log.w(TAG, "Enhanced voice unavailable at $rate Hz; the microphone goes out unprocessed")
                return
            }
            Log.i(TAG, "Enhanced voice on for the microphone: $rate Hz, latency ${current.latencyMillis} ms" +
                if (rate != SPEECH_RATE) " (no echo reference: the speech channel is $SPEECH_RATE Hz)" else "")
            pipeline = current
        }
        current.process(data, 0, length - length % 2, null)
    }

    /** From HostIntegration.playbackPcm, on a playback thread, after CarLink's level boost. */
    fun onPlayback(channel: Int, data: ByteArray, length: Int) {
        if (channel != Channel.ID_AU1) return
        val current = pipeline ?: return
        if (current.sampleRate != SPEECH_RATE || System.nanoTime() - lastMicNanos > RENDER_WINDOW_NANOS) return
        current.pushRender(data, 0, length, 1)
    }

    private fun release() {
        val current = pipeline ?: return
        pipeline = null
        Log.i(TAG, current.summary())
        current.close()
    }
}
