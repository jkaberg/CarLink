package com.carlink.core.voice

import android.util.Log
import java.io.Closeable
import java.util.Locale
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Enhanced voice's microphone pipeline (docs/ENHANCED_VOICE.md): WebRTC's audio processing (high-pass, AEC3 echo
 * cancelling against the far end, noise suppression, AGC2) and, for calls at 16 kHz, GTCRN neural noise removal.
 *
 * [process] takes PCM16LE blocks of any length and returns as many samples in place, delayed by [latencyMillis].
 * The far end comes with each block ([process]'s reference, CarPlay) or from the playback thread ([pushRender],
 * Android Auto). [process] runs on one thread; [pushRender] may run on another; [close] waits for both.
 */
class VoicePipeline private constructor(
    private var handle: Long,
    val sampleRate: Int,
    val mode: Mode,
) : Closeable {
    enum class Mode(internal val native: Int) {
        /** A phone call: everything, AI noise removal at 16 kHz. */
        CALL(0),
        /** Speech recognition (the assistant, dictation): echo cancelling and gentle cleanup only. */
        ASSISTANT(1),
    }

    data class Stats(
        val erleDb: Double,
        val delayMs: Int,
        val echoLikelihood: Double,
        val capturedSamples: Long,
        val renderMissing: Long,
        val renderDropped: Long,
        val underruns: Long,
        val neural: Boolean,
        val echo: Boolean,
    )

    private val lock = ReentrantReadWriteLock()
    private val values = DoubleArray(9)

    val latencyMillis: Int = (VoiceNative.nativeLatency(handle) * 1000L / sampleRate).toInt()

    /** Processes [length] bytes of [pcm] from [offset] in place; [reference] holds as many far-end samples, or null. */
    fun process(pcm: ByteArray, offset: Int, length: Int, reference: ShortArray? = null): Boolean = lock.read {
        handle != 0L && VoiceNative.nativeProcess(handle, pcm, offset, length, reference)
    }

    /** Queues far-end PCM16LE audio interleaved over [channels], at [sampleRate]. */
    fun pushRender(pcm: ByteArray, offset: Int, length: Int, channels: Int) = lock.read {
        if (handle != 0L) VoiceNative.nativePushRender(handle, pcm, offset, length, channels)
    }

    fun stats(): Stats? = lock.read {
        if (handle == 0L) return null
        synchronized(values) {
            VoiceNative.nativeStats(handle, values)
            Stats(values[0], values[1].toInt(), values[2], values[3].toLong(), values[4].toLong(), values[5].toLong(),
                values[6].toLong(), values[7] != 0.0, values[8] != 0.0)
        }
    }

    /** One line for the session log: what ran and how it did. */
    fun summary(): String {
        val s = stats() ?: return "Enhanced voice: closed"
        val seconds = s.capturedSamples / sampleRate.toDouble()
        val erle = if (s.erleDb.isNaN()) "unknown" else String.format(Locale.US, "%.1f dB", s.erleDb)
        val delay = if (s.delayMs < 0) "unknown" else "${s.delayMs} ms"
        return String.format(Locale.US,
            "Enhanced voice: %s at %d Hz for %.1f s, AI noise removal %s, echo reduction %s, echo delay %s, " +
                "latency %d ms, far end missing %d / dropped %d samples, %d underruns",
            mode.name.lowercase(Locale.US), sampleRate, seconds, if (s.neural) "on" else "off", erle, delay,
            latencyMillis, s.renderMissing, s.renderDropped, s.underruns)
    }

    override fun close() = lock.write {
        val current = handle
        handle = 0L
        if (current != 0L) VoiceNative.nativeDestroy(current)
    }

    companion object {
        private const val TAG = "CarLink-Voice"

        /** False where the native library is missing (unit tests, an ABI without it): callers keep the engines' own. */
        val available: Boolean get() = VoiceNative.available

        /**
         * Null when the library is missing or refuses [sampleRate]. [frameHint]: the block size in samples when it
         * is constant (removes the 10 ms framing delay when it is a multiple of 10 ms). [neural]: allow GTCRN.
         */
        fun create(sampleRate: Int, mode: Mode, frameHint: Int = 0, neural: Boolean = true): VoicePipeline? {
            if (!VoiceNative.available) return null
            val handle = runCatching { VoiceNative.nativeCreate(sampleRate, mode.native, frameHint, neural) }
                .onFailure { Log.w(TAG, "pipeline create failed", it) }
                .getOrDefault(0L)
            if (handle == 0L) {
                Log.w(TAG, "no pipeline for ${mode.name} at $sampleRate Hz")
                return null
            }
            return VoicePipeline(handle, sampleRate, mode)
        }
    }
}

/** JNI of libcarlink_voice (src/main/cpp). */
internal object VoiceNative {
    val available: Boolean by lazy {
        runCatching {
            System.loadLibrary("carlink_apm")
            System.loadLibrary("carlink_voice")
            true
        }.onFailure { Log.w("CarLink-Voice", "Enhanced voice library unavailable", it) }.getOrDefault(false)
    }

    @JvmStatic external fun nativeCreate(rate: Int, mode: Int, frameHint: Int, neural: Boolean): Long
    @JvmStatic external fun nativeLatency(handle: Long): Int
    @JvmStatic external fun nativeProcess(handle: Long, pcm: ByteArray, offset: Int, length: Int, reference: ShortArray?): Boolean
    @JvmStatic external fun nativePushRender(handle: Long, pcm: ByteArray, offset: Int, length: Int, channels: Int)
    @JvmStatic external fun nativeStats(handle: Long, out: DoubleArray)
    @JvmStatic external fun nativeDestroy(handle: Long)
}
