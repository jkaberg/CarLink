package com.carlink.core.voice

import android.util.Log
import com.carlink.core.diagnostics.EventLog
import com.shilapi.xcertplay.media.HostVoiceProcessor

/**
 * Settings › Sound › Enhanced voice for CarPlay calls (docs/ENHANCED_VOICE.md). DiPlay asks
 * `HostAudio.callVoiceProcessor` for a canceller whenever it would build its own Speex one (call echo cancellation
 * on); this answers with a [VoicePipeline] in [VoicePipeline.Mode.CALL], or null to keep Speex.
 *
 * Siri is left as DiPlay records it: DiPlay has no far-end reference for it, and recognisers do better on
 * the plain microphone than on a call-tuned one. Android Auto's side is [AaVoice] in ":aa".
 */
object EnhancedVoice {
    private const val TAG = "CarLink-Voice"

    /** The value for `HostAudio.callVoiceProcessor`: set while Enhanced voice is on, null for DiPlay's own. */
    fun carPlayHook(enabled: Boolean): ((Int, Int) -> HostVoiceProcessor?)? = if (enabled) ::callProcessor else null

    internal fun callProcessor(frameSamples: Int, sampleRate: Int): HostVoiceProcessor? {
        val pipeline = VoicePipeline.create(sampleRate, VoicePipeline.Mode.CALL, frameHint = frameSamples)
        if (pipeline == null) {
            EventLog.add(TAG, "Enhanced voice unavailable for a $sampleRate Hz call; DiPlay's own echo canceller runs")
            return null
        }
        EventLog.add(TAG, "Enhanced voice on for the call: $sampleRate Hz, ${frameSamples}-sample frames, " +
            "latency ${pipeline.latencyMillis} ms")
        return CallProcessor(pipeline)
    }

    private class CallProcessor(private val pipeline: VoicePipeline) : HostVoiceProcessor {
        override fun process(frame: ByteArray, reference: ShortArray): Boolean =
            pipeline.process(frame, 0, frame.size, reference)

        override fun close() {
            val summary = runCatching { pipeline.summary() }.getOrElse { "Enhanced voice: no summary (${it.message})" }
            pipeline.close()
            EventLog.add(TAG, summary)
            Log.i(TAG, summary)
        }
    }
}
