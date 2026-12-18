package com.andrerinas.openheadunit.aap

// CarLink: new file. The `PERF ttff` line of a session (docs/VENDOR_CHANGES.md, docs/perf/LEDGER.md).

import android.media.MediaCodec
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.DiagnosticJournal
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLongArray

/**
 * Where the time to the first picture goes: one stamp per step of a session, all
 * `SystemClock.elapsedRealtime()` (one clock for the main process and `:aa`), written as a single
 * line when the first frame has been rendered.
 *
 * Cost: a step is one compare-and-set into an array made once, taken the first time the step
 * happens (a few dozen stores per session, none per frame or audio buffer). The line is built and
 * logged once, from the thread that reports the first rendered frame. [begin] starts a session and
 * clears the previous one, so nothing carries over.
 */
object TtffMarks {
    enum class Step(val label: String) {
        START_CMD("start-cmd"), SVC("svc"), GROUP_REQ("group-req"), GROUP("group"), CREDS("creds"),
        POKE("poke"), POKE_CONN("poke-conn"), RFCOMM("rfcomm"), TYPE1("type1"), TYPE3("type3"),
        JOINED("joined"), TCP("tcp"), TLS("tls"), ACT("act"), SURFACE("surface"), READ("read"),
        SD("sd"), FOCUS("focus"), CODEC_UP("codec-up"), RENDER("render"),
    }

    /**
     * The handler the codec's frame-rendered callback runs on: a thread of its own, never the main
     * looper (with the frame trace on the callback comes once per frame). Made on first use.
     */
    @Volatile private var renderThread: android.os.HandlerThread? = null
    @Synchronized fun renderCallbackHandler(): android.os.Handler {
        val t = renderThread ?: android.os.HandlerThread("carlink-render-cb", Process.THREAD_PRIORITY_BACKGROUND).also { it.start(); renderThread = it }
        return android.os.Handler(t.looper)
    }

    /** Milliseconds from the trigger to the first drawn frame of the last written session, or -1. */
    @Volatile @JvmStatic var lastTotalMs: Long = -1L

    private val stamps = AtomicLongArray(Step.values().size)
    private val notes = ConcurrentHashMap<String, String>()
    private val written = AtomicBoolean(true) // nothing is written until a session began
    @Volatile private var t0 = 0L
    @Volatile private var trigger = ""
    @Volatile private var transport = ""

    /** Starts a session's stamps. [t0Millis] is the host's trigger time (0 = now). */
    fun begin(t0Millis: Long, trigger: String, transport: String, path: String?, now: Long = SystemClock.elapsedRealtime()) {
        reset(if (t0Millis in 1..now) t0Millis else now, trigger, transport)
        if (!path.isNullOrEmpty()) notes["path"] = path
        mark(Step.START_CMD, now)
    }

    /**
     * A bring-up the service starts itself (a reconnect on a running service). A session that is
     * still waiting for its first frame keeps its origin (a repeated poke is not a new session).
     */
    fun beginBringUp(reason: String, now: Long = SystemClock.elapsedRealtime()) {
        if (!written.get()) return
        reset(now, reason, "")
    }

    private fun reset(origin: Long, trigger: String, transport: String) {
        for (i in 0 until stamps.length()) stamps.set(i, 0L)
        notes.clear()
        this.t0 = origin
        this.trigger = trigger
        this.transport = transport
        written.set(false)
        lastTotalMs = -1L
    }

    fun mark(step: Step, now: Long = SystemClock.elapsedRealtime()) {
        if (written.get()) return
        stamps.compareAndSet(step.ordinal, 0L, now)
    }

    /** A fact about this session (`group=kept`, `carrier=...`): last write wins, kept until the next [begin]. */
    fun note(key: String, value: String) {
        if (!written.get()) notes[key] = value
    }

    /** Whether [step] has been stamped in this session. */
    fun stamped(step: Step): Boolean = stamps.get(step.ordinal) != 0L

    fun noteOf(key: String): String? = notes[key]

    /** The wireless timeline phases that are also steps of the line. */
    fun mark(phase: WirelessTimeline.Phase) {
        stepOf(phase)?.let { mark(it) }
    }

    internal fun stepOf(phase: WirelessTimeline.Phase): Step? = when (phase) {
        WirelessTimeline.Phase.GROUP_CREATE -> Step.GROUP_REQ
        WirelessTimeline.Phase.GROUP_CREATED -> Step.GROUP
        WirelessTimeline.Phase.CREDENTIALS -> Step.CREDS
        WirelessTimeline.Phase.POKE_START -> Step.POKE
        WirelessTimeline.Phase.POKE_CONNECTED -> Step.POKE_CONN
        WirelessTimeline.Phase.PHONE_RFCOMM -> Step.RFCOMM
        WirelessTimeline.Phase.WIFI_START_REQUEST -> Step.TYPE1
        WirelessTimeline.Phase.WIFI_INFO_RESPONSE -> Step.TYPE3
        WirelessTimeline.Phase.PHONE_JOINED -> Step.JOINED
        WirelessTimeline.Phase.TCP_ACCEPTED -> Step.TCP
        else -> null
    }

    /**
     * The decoder reported the first frame drawn ([MediaCodec.OnFrameRenderedListener]; before API 23
     * the release call, [firstFrameReleased]). Writes the line once.
     */
    fun firstRendered() {
        if (written.get()) return
        mark(Step.RENDER)
        write()
    }

    /** API < 23 has no render callback: the release of the first frame stands in for it. */
    fun firstFrameReleased() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) firstRendered()
    }

    private fun write() {
        if (!written.compareAndSet(false, true)) return
        val line = format(
            origin = t0, trigger = trigger, transport = transport,
            process = if (Build.VERSION.SDK_INT >= 24 && Process.getStartElapsedRealtime() >= t0) "cold" else "warm",
            notes = notes.toSortedMap(), stamps = Step.values().map { it.label to stamps.get(it.ordinal) },
        )
        lastTotalMs = stamps.get(Step.RENDER.ordinal).let { if (it > 0L && it >= t0) it - t0 else -1L } // CarLink: PERF session
        runCatching {
            Log.i(AppLog.TAG, line)
            DiagnosticJournal.record(Log.INFO, line)
        }
    }

    internal fun format(
        origin: Long, trigger: String, transport: String, process: String,
        notes: Map<String, String>, stamps: List<Pair<String, Long>>,
    ): String = buildString {
        append("PERF ttff aa")
        append(" transport=").append(transport.ifEmpty { "-" })
        append(" trig=").append(trigger.ifEmpty { "-" })
        append(" aa=").append(process)
        for ((k, v) in notes) append(' ').append(k).append('=').append(v.replace(' ', '_'))
        val render = stamps.firstOrNull { it.first == Step.RENDER.label }?.second ?: 0L
        append(" total-ms=").append(if (render > 0L && render >= origin) render - origin else -1)
        for ((label, at) in stamps) {
            append(' ').append(label).append("-ms=")
            if (at <= 0L || at < origin) append('-') else append(at - origin)
        }
    }
}
