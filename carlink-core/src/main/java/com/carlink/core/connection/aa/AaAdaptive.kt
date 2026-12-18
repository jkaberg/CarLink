package com.carlink.core.connection.aa

import android.content.Context
import com.andrerinas.openheadunit.HostIntegration
import com.andrerinas.openheadunit.aap.protocol.Channel
import com.carlink.core.learn.AudioBufferLadder
import com.carlink.core.learn.SessionQuality

/**
 * ":aa" side of the adaptive loop (docs/perf/ADAPTIVE.md). Everything here runs once per DiAuto's 5 s video
 * window or once per audio track, never per frame or buffer:
 * - the video windows are summed and sent to the main process when the session ends;
 * - the media track's underruns move the audio buffer one step between streams ([AudioBufferLadder]); the
 *   main process stores the state each stream ends with and seeds the next session with it.
 *
 * Only while the main process wrote [AUTO_KEY] (Audio delay Normal); otherwise DiAuto's own multiplier stands.
 */
internal object AaAdaptive {
    const val AUTO_KEY = "carlink-audio-auto"
    const val LEVEL_KEY = "carlink-audio-level"
    const val CLEAN_KEY = "carlink-audio-clean-s"

    private val lock = Any()
    private var quality = SessionQuality(30)
    // The `PERF session` line's Android Auto side (docs/perf/EVALUATE.md): one add per window, per ping or per audio stream.
    private val fps = com.carlink.core.perf.SessionSummary.Series()
    private val rtt = com.carlink.core.perf.SessionSummary.RttHistogram()
    private var underrunsTotal = 0
    private var audioSecondsTotal = 0
    private val music = com.carlink.core.connection.MusicWatch()
    @Volatile private var auto = false
    @Volatile private var state = AudioBufferLadder.ANDROID_AUTO.initial()

    /** Per start (AaCommandReceiver, before the engine runs): the session's seed. */
    fun begin(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(com.andrerinas.openheadunit.utils.Settings.PREFS_NAME, Context.MODE_PRIVATE)
        synchronized(lock) { quality = SessionQuality(30); underrunsTotal = 0; audioSecondsTotal = 0 }
        fps.clear(); rtt.clear(); music.reset()
        auto = prefs.getBoolean(AUTO_KEY, false)
        state = AudioBufferLadder.State(
            prefs.getInt(LEVEL_KEY, AudioBufferLadder.ANDROID_AUTO.defaultIndex).coerceIn(0, AudioBufferLadder.ANDROID_AUTO.levelCount - 1),
            prefs.getInt(CLEAN_KEY, 0).coerceAtLeast(0))
    }

    fun install(app: Context) {
        HostIntegration.onVideoWindow = { elapsed, rendered, fed, dropped, skipped, wait ->
            synchronized(lock) { quality.addAndroidAutoWindow(elapsed, rendered, fed, dropped, skipped, wait) }
            if (elapsed > 0) fps.add(rendered * 1000.0 / elapsed)
        }
        HostIntegration.onPingRtt = { rtt.add(it) }
        HostIntegration.onPingWindow = { _, unanswered, wouldTimeout, fired -> rtt.window(unanswered, wouldTimeout, fired) }
        HostIntegration.audioBufferMultiplier = { channel, _ ->
            if (auto && channel == Channel.ID_AUD) AudioBufferLadder.ANDROID_AUTO_MULTIPLIERS[state.index] else null
        }
        HostIntegration.onAudioStreamEnd = { channel, underruns, playedMs ->
            if (channel == Channel.ID_AUD) { music.streamEnded(); onMediaStreamEnd(app, underruns, playedMs) }
        }
        HostIntegration.onAudioWindow = { channel, underruns ->
            if (channel == Channel.ID_AUD && music.window(underruns)) AaEngineHooks.sendEvent(app, AaProtocol.KIND_MUSIC_BROKE_UP, "underruns=$underruns")
        }
    }

    private fun onMediaStreamEnd(app: Context, underruns: Int, playedMs: Long) {
        val seconds = playedMs / 1000.0
        synchronized(lock) { underrunsTotal += underruns; audioSecondsTotal += seconds.toInt() }
        val before = state
        val after = AudioBufferLadder.ANDROID_AUTO.next(before, underruns, seconds)
        if (underruns > 0) com.carlink.core.perf.PerfProbe.emit("audio underruns=$underruns stream=${seconds.toInt()}s multiplier=${AudioBufferLadder.ANDROID_AUTO_MULTIPLIERS[before.index]}")
        if (!auto) return
        state = after
        AaEngineHooks.sendEvent(app, AaProtocol.KIND_AUDIO, "state=${after.encode()};underruns=$underruns;seconds=${seconds.toInt()}")
    }

    /** The session ended: its video totals go to the main process, which judges the picture rung. */
    fun flush(app: Context) {
        val (text, extras) = synchronized(lock) {
            val q = quality.encode(); quality = SessionQuality(30)
            q to com.carlink.core.perf.SessionSummary.encodeAa(fps.percentile(50), com.andrerinas.openheadunit.aap.TtffMarks.lastTotalMs,
                rtt.summary(), underrunsTotal, audioSecondsTotal, if (auto) AudioBufferLadder.ANDROID_AUTO_MULTIPLIERS[state.index] else null)
        }
        AaEngineHooks.sendEvent(app, AaProtocol.KIND_QUALITY, "$text;$extras")
    }
}
