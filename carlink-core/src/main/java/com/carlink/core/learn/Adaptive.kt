package com.carlink.core.learn

import android.content.Context
import android.os.Build
import com.carlink.core.connection.PictureChoice
import com.carlink.core.connection.SessionPlan
import com.carlink.core.core.Engine
import com.carlink.core.detect.KnownPhones
import com.carlink.core.diagnostics.EventLog
import com.carlink.core.perf.Perf
import com.carlink.core.perf.SessionSummary
import java.util.concurrent.Executors

/**
 * The session-level learning loop (docs/perf/ADAPTIVE.md). At a session's start [begin] applies the remembered
 * picture rung and audio buffer; while it runs the engines' own 5 s windows are summed (a few additions per
 * window, nothing per frame or buffer); at its end the verdict moves the memory by at most one rung. Reads happen
 * on the session worker at start; writes and evaluation run on one background thread, so neither touches the
 * main thread or a media thread.
 */
object Adaptive {
    private val executor by lazy { Executors.newSingleThreadExecutor { Thread(it, "carlink-learn").apply { isDaemon = true } } }
    private val lock = Any()
    /** Tests run the background work inline. */
    internal var inline = false
    private fun background(block: () -> Unit) { if (inline) block() else executor.execute(block) }

    internal class Open(
        val engine: Engine, val picKey: String?, val applied: Int, val labels: List<String>, val audioKey: String,
        val quality: SessionQuality,
        // The `PERF session` line (docs/perf/EVALUATE.md).
        val transport: String, val path: String, val startedAt: Long, val picture: String, val safe: String,
    ) {
        var mediaUnderruns = 0
        var mediaSeconds = 0.0
        @Volatile var endReason: String? = null
        @Volatile var endedAt = 0L
        @Volatile var ttffMs = -1L
        val fps = SessionSummary.Series()
    }

    private var open: Open? = null
    @Volatile private var store: LearnedStore? = null

    private fun store(context: Context): LearnedStore = store ?: synchronized(lock) {
        store ?: PrefsLearnedStore(context.applicationContext.getSharedPreferences(PrefsLearnedStore.FILE, Context.MODE_PRIVATE)).also { store = it }
    }

    internal fun useStore(testStore: LearnedStore?) { store = testStore; open = null; inline = testStore != null }

    /** "Reset learned": the session in flight is not judged against memory that was just cleared. */
    fun forgetOpen() { synchronized(lock) { open = null } }

    fun deviceId(): String = "${Build.MANUFACTURER}/${Build.MODEL}"

    fun phoneId(plan: SessionPlan): String =
        plan.phoneAddress?.let { KnownPhones.normalize(it) } ?: plan.phoneName?.lowercase()?.trim()?.ifBlank { null } ?: "phone"

    fun pictureKey(engine: Engine, device: String, plan: SessionPlan) =
        "${engine.name}|$device|${phoneId(plan)}|${plan.path?.name ?: plan.transport.name}"

    fun audioKey(engine: Engine, device: String) = "${AUDIO_PREFIX}${engine.name}|$device"

    /** The rung for this session's Automatic picture, from the car's memory (worker thread). */
    class Applied(val choice: PictureChoice, val offset: Int, val labels: List<String>, val key: String)

    fun applyPicture(context: Context, engine: Engine, plan: SessionPlan, ceiling: PictureChoice, device: String = deviceId()): Applied {
        val rungs = PictureLadder.rungs(engine, ceiling)
        val key = pictureKey(engine, device, plan)
        val offset = LadderMemory(store(context)).offset(key, rungs.size)
        if (offset > 0) EventLog.add("CarLink", "Automatic picture: ${rungs[offset].label}, ${offset} step(s) below the maximum (${rungs[0].label}); " +
            LadderMemory(store(context)).state(key).why)
        return Applied(rungs[offset].choice, offset, rungs.map { it.label }, key)
    }

    /** The audio buffer state to start with (worker thread). */
    fun audioState(context: Context, engine: Engine, device: String = deviceId()): AudioBufferLadder.State {
        val ladder = if (engine == Engine.ANDROID_AUTO) AudioBufferLadder.ANDROID_AUTO else AudioBufferLadder.CARPLAY
        return ladder.decode(store(context).get(audioKey(engine, device)))
    }

    /**
     * A session starts (worker thread): the previous one, if still open, is judged first. [applied] is null
     * when the picture was not Automatic (nothing to learn about the ladder).
     */
    fun begin(context: Context, engine: Engine, applied: Applied?, targetFps: Int, device: String = deviceId(),
              transport: String = "", path: String = "", safe: String = "", now: Long = android.os.SystemClock.elapsedRealtime()) {
        // A previous session still open ends here: another one starts (a retry, a path change).
        noteEnd("replaced")
        finish(context)
        synchronized(lock) {
            val rung = applied?.let { it.labels.getOrNull(it.offset) } ?: "fixed"
            open = Open(engine, applied?.key, applied?.offset ?: 0, applied?.labels.orEmpty(), audioKey(engine, device), SessionQuality(targetFps),
                transport, path, now, rung, safe)
        }
    }

    /** Why the open session ends, first word wins (the end events come in a chain: failure, then stop). */
    fun noteEnd(reason: String, now: Long = android.os.SystemClock.elapsedRealtime()) {
        synchronized(lock) { open?.let { if (it.endReason == null) { it.endReason = reason; it.endedAt = now } } }
    }

    /** The first picture was drawn, [ms] after the trigger (CarPlay; Android Auto sends its own with the quality). */
    fun noteTtff(ms: Long) {
        synchronized(lock) { open?.let { if (it.ttffMs < 0) it.ttffMs = ms } }
    }

    // ---- window feeds: called once per engine window ----

    fun onCarPlayVideoWindow(seconds: Double, rxFps: Double, shownFps: Double, decodeP90Ms: Int, recoveries: Int) {
        synchronized(lock) {
            open?.takeIf { it.engine == Engine.CARPLAY }?.let {
                it.quality.addCarPlayWindow(seconds, rxFps, shownFps, decodeP90Ms, recoveries)
                if (seconds > 0) it.fps.add(shownFps)
            }
        }
    }

    /** CarPlay's music stream, one window: only windows the track was playing count toward the rate. */
    fun onCarPlayAudioWindow(channel: String, underruns: Int, windowMillis: Long, playing: Boolean) {
        if (channel != "MEDIA" || !playing) return
        synchronized(lock) {
            open?.takeIf { it.engine == Engine.CARPLAY }?.let { it.mediaUnderruns += underruns; it.mediaSeconds += windowMillis / 1000.0 }
        }
        if (underruns > 0) EventLog.add(Perf.TAG, "audio underruns=$underruns window=${windowMillis / 1000}s channel=$channel")
    }

    // ---- session end ----

    /** CarPlay: the session ends (adapter stop), or a new one begins. Android Auto ends through [onAndroidAutoQuality]. */
    fun finish(context: Context) {
        val s = synchronized(lock) { open?.takeIf { it.engine == Engine.CARPLAY }?.also { open = null } } ?: return
        val app = context.applicationContext
        background { runCatching { judge(app, s) } }
    }

    /** ":aa" sent its video totals when the session ended. */
    fun onAndroidAutoQuality(context: Context, detail: String?) {
        val s = synchronized(lock) { open?.takeIf { it.engine == Engine.ANDROID_AUTO }?.also { open = null } } ?: return
        val app = context.applicationContext
        val parsed = SessionQuality.decode(0, detail)
        val extras = SessionSummary.decodeAa(detail)
        background { runCatching { judge(app, s, parsed, extras) } }
    }

    /** ":aa" sent the audio buffer state a media stream ended with. */
    fun onAndroidAutoAudio(context: Context, detail: String?) {
        val d = com.carlink.core.connection.aa.AaProtocol.parseDetail(detail)
        val state = d["state"] ?: return
        val key = synchronized(lock) { open?.takeIf { it.engine == Engine.ANDROID_AUTO }?.audioKey } ?: audioKey(Engine.ANDROID_AUTO, deviceId())
        val app = context.applicationContext
        background {
            runCatching {
                val st = store(app)
                val before = st.get(key)
                st.put(key, state)
                if (before != state) EventLog.add(Perf.TAG, "audio buffer state ${before ?: "-"} -> $state underruns=${d["underruns"]} played=${d["seconds"]}s")
            }
        }
    }

    private fun judge(app: Context, s: Open, android: SessionQuality? = null, extras: Map<String, String> = emptyMap()) {
        val st = store(app)
        val q = android ?: s.quality
        val verdict = q.verdict()
        EventLog.add(Perf.TAG, "session quality ${s.engine.name.lowercase()} ${q.encode()} verdict=${verdict.kind.name.lowercase()} (${verdict.why})")
        runCatching { EventLog.add("CarLink", sessionLine(st, s, q, extras)) }
        if (s.picKey != null && s.labels.isNotEmpty()) {
            val before = s.applied
            val next = LadderMemory(st).record(s.picKey, s.applied, s.labels, verdict)
            if (verdict.kind != SessionQuality.Kind.NEUTRAL) EventLog.add("CarLink", "Automatic picture: ${next.why} (rung $before -> ${next.offset})")
        }
        if (s.engine == Engine.CARPLAY && s.mediaSeconds > 0) {
            val key = s.audioKey
            val cur = AudioBufferLadder.CARPLAY.decode(st.get(key))
            val next = AudioBufferLadder.CARPLAY.next(cur, s.mediaUnderruns, s.mediaSeconds)
            if (next != cur) {
                st.put(key, next.encode())
                EventLog.add("CarLink", "CarPlay music buffer ${if (next.index > cur.index) "raised" else "lowered"}: ${s.mediaUnderruns} underruns in ${s.mediaSeconds.toInt()} s")
            } else if (next.encode() != st.get(key)) st.put(key, next.encode())
        }
    }

    /** The `PERF session` line for [s] (docs/perf/EVALUATE.md). Runs once per session, off every hot path. */
    internal fun sessionLine(st: LearnedStore, s: Open, q: SessionQuality, extras: Map<String, String>): String {
        val aa = s.engine == Engine.ANDROID_AUTO
        val ended = s.endedAt.takeIf { it > 0 } ?: android.os.SystemClock.elapsedRealtime()
        val ttff = if (aa) extras["ttff"]?.toLongOrNull() ?: -1L else s.ttffMs
        val fps = if (aa) extras["fps"]?.toDoubleOrNull() ?: -1.0 else s.fps.percentile(50)
        val underruns = if (aa) extras["ur"]?.toIntOrNull() ?: 0 else s.mediaUnderruns
        val audioSeconds = if (aa) extras["as"]?.toIntOrNull() ?: 0 else s.mediaSeconds.toInt()
        val audio = if (aa) extras["abuf"]?.let { "${it}x" } ?: "fixed"
            else "L${AudioBufferLadder.CARPLAY.decode(st.get(s.audioKey)).index}"
        return SessionSummary.format(SessionSummary.Facts(
            engine = s.engine.name.lowercase(), transport = s.transport, path = s.path,
            wallMs = (ended - s.startedAt).coerceAtLeast(0), end = s.endReason ?: "unknown", ttffMs = ttff,
            videoSeconds = q.seconds, fpsP50 = fps, fed = q.fed, dropped = q.dropped, skipped = q.skipped,
            recoveries = q.recoveries, badWindows = q.badWindows, windows = q.windows,
            underruns = underruns, audioSeconds = audioSeconds, ping = if (aa) SessionSummary.pingOf(extras) else null,
            picture = s.picture, safe = s.safe, audio = audio,
            expSession = Perf.experiments?.current?.number ?: 0L, exp = Perf.experiments?.current?.token() ?: "exp=none"))
    }

    internal const val AUDIO_PREFIX = "aud|"
}
