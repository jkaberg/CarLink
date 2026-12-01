package com.andrerinas.openheadunit.aap

/**
 * CarLink (experiment `aa-ack-after-decode`, docs/perf/OFFICIAL_AA_RECEIVER.md #3): the video
 * acknowledgements owed to the phone, counted so that every one is paid exactly once.
 *
 * Upstream acks each video message when it arrives. BYD's receiver acks each frame when the decoder
 * releases it, so the phone's window measures what the car can show instead of what its socket
 * can take. That only works if no message ever stays unpaid: a message that will not produce a
 * decoded frame (codec configuration, a frame dropped before or at the decoder, a frame lost to a
 * restart, a lost surface or the end of the session) leaks one slot of the phone's window, and with
 * 16 slots the picture freezes after 16 of them.
 *
 * The books: [onMessage] opens a credit when a media message starts (first fragment). Each credit is
 * closed by exactly one of
 * - [onOutput]: the decoder released a frame (one credit per released frame, oldest first);
 * - [onNeverOutput]: the message is known to produce none (the decoder, the assembler and the
 *   transport say so on every path that loses a message);
 * - [drain]: everything in flight is moot (decoder stop, flush, surface loss, restart);
 * - [expire], the safety valve: a credit older than [timeoutMs] is closed because something we did
 *   not foresee swallowed it. BYD gives up on an input after about 1.1 s. A valve ack is a symptom
 *   and is counted and logged as one.
 *
 * Closing a credit sends one ack through [send]. Credits are anonymous (the phone only counts), so
 * a close with nothing open is ignored and an output can never ack more than was received; the
 * worst a mismatch costs is an ack a little early.
 *
 * Thread-safe: the read thread opens credits, the feed and output threads and the decoder's stop
 * close them, a timer runs the valve. One short monitor per event, no allocation; [send] runs
 * outside it.
 */
internal class VideoAckLedger(
    private val send: () -> Unit,
    /** Where `flow …` lines go (the engine's journal, as `PERF flow …`). */
    private val log: (String) -> Unit = {},
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    capacity: Int = DEFAULT_CAPACITY,
) {
    private val lock = Any()
    private val opened = LongArray(capacity) // arrival times, a ring
    private var head = 0
    private var size = 0
    private var closed = false
    private var lastOutputMs = -1L

    // Counters since the last summary line.
    private var credits = 0
    private var released = 0
    private var fromOutput = 0
    private var fromNever = 0
    private var fromValve = 0
    private var extraOutputs = 0
    private var wouldDrop = 0
    private var maxOutstanding = 0
    private var windowStartMs = -1L

    /** Credits open right now. */
    val outstanding: Int get() = synchronized(lock) { size }

    /** A media message started (its first fragment arrived) at [nowMs]. */
    fun onMessage(nowMs: Long) {
        var overflow = false
        synchronized(lock) {
            if (closed) return
            if (windowStartMs < 0) windowStartMs = nowMs
            if (size == opened.size) {
                // The phone sent past the window it was given; do not lose count, pay the oldest.
                pop()
                fromNever++
                overflow = true
            }
            opened[(head + size) % opened.size] = nowMs
            size++
            credits++
            if (size > maxOutstanding) maxOutstanding = size
        }
        if (overflow) send()
    }

    /** The decoder released one decoded frame (shown or not) at [nowMs]. */
    fun onOutput(nowMs: Long) {
        var pay = false
        synchronized(lock) {
            if (closed) return
            released++
            lastOutputMs = nowMs
            if (size > 0) { pop(); fromOutput++; pay = true } else extraOutputs++
        }
        if (pay) send()
    }

    /** One message will never produce a decoded frame (config buffer, dropped, no decoder or surface). */
    fun onNeverOutput() {
        var pay = false
        synchronized(lock) {
            if (closed) return
            if (size > 0) { pop(); fromNever++; pay = true }
        }
        if (pay) send()
    }

    /** Everything in flight is moot: the decoder stopped, restarted or lost its surface. */
    fun drain() {
        var n: Int
        synchronized(lock) {
            if (closed) return
            n = size
            fromNever += n
            head = 0
            size = 0
        }
        repeat(n) { send() }
    }

    /** The output path would have discarded a decoded frame here; the experiment shows it instead. */
    fun onWouldDrop() {
        synchronized(lock) { wouldDrop++ }
    }

    /**
     * The safety valve: pays every credit older than [timeoutMs]. Returns how many. Call a few times
     * a second from any thread that does not depend on the decoder (a decoder that died is exactly
     * when nothing else would).
     */
    fun expire(nowMs: Long): Int {
        var n = 0
        var oldestAge = 0L
        var left = 0
        var sinceOutput = 0L
        synchronized(lock) {
            if (closed) return 0
            while (size > 0 && nowMs - opened[head] >= timeoutMs) {
                if (n == 0) oldestAge = nowMs - opened[head]
                pop(); n++
            }
            if (n == 0) return 0
            fromValve += n
            left = size
            sinceOutput = if (lastOutputMs < 0) -1L else nowMs - lastOutputMs
        }
        log("flow valve acked=$n oldest=${oldestAge}ms still-open=$left since-last-release=${sinceOutput}ms")
        repeat(n) { send() }
        return n
    }

    /**
     * The rolling summary, at most every [WINDOW_MS], and only when something happened:
     * `flow window 5.0s outstanding-max=9 credits=150 released=148 acks output=146 never=4 valve=0
     * extra-out=0 would-drop=7`. The counters restart with each line.
     */
    fun summary(nowMs: Long): String? {
        val line: String
        synchronized(lock) {
            if (closed || windowStartMs < 0 || nowMs - windowStartMs < WINDOW_MS) return null
            val span = (nowMs - windowStartMs) / 1000.0
            val any = credits or released or fromNever or fromValve or extraOutputs or wouldDrop
            line = if (any == 0) "" else String.format(java.util.Locale.ROOT,
                "flow window %.1fs outstanding-max=%d credits=%d released=%d acks output=%d never=%d valve=%d extra-out=%d would-drop=%d",
                span, maxOutstanding, credits, released, fromOutput, fromNever, fromValve, extraOutputs, wouldDrop)
            windowStartMs = nowMs
            credits = 0; released = 0; fromOutput = 0; fromNever = 0; fromValve = 0
            extraOutputs = 0; wouldDrop = 0; maxOutstanding = size
        }
        return line.ifEmpty { null }
    }

    /** The session ended: no more acks (the link is gone), no more counting. */
    fun close() {
        synchronized(lock) { closed = true; size = 0; head = 0 }
    }

    private fun pop() {
        head = (head + 1) % opened.size
        size--
    }

    companion object {
        /** Nothing released for this long with credits open: pay them (BYD gives up on an input at about 1.1 s). */
        const val DEFAULT_TIMEOUT_MS = 1000L
        const val DEFAULT_CAPACITY = 64
        const val WINDOW_MS = 5000L
    }
}
