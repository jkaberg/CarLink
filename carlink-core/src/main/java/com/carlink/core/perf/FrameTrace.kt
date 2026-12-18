package com.carlink.core.perf

/**
 * Follows each Android Auto video frame from the phone to the screen and says where a gap on the
 * screen came from (PERF frame / PERF miss lines, docs/perf/LEDGER.md).
 *
 * Per frame: the phone's own frame time (from the stream), when its first and last bytes arrived,
 * when it entered the decoder, and when the codec reports it on screen. The phone's clock is not
 * the car's, so the link delay is relative: arrival minus phone time, less the smallest such value
 * in the last [BASELINE_NS]. A screen gap over [MISS_NS] is blamed on:
 * - phone: the phone's own frame times are as far apart as the gap (it sent nothing new);
 * - link: the frame that ended the gap arrived late compared with the one before it;
 * - car: frames arrived but were decoded or shown late, or were thrown away;
 * - mixed: none of these explains at least half of the gap.
 *
 * Thread-safe; [sink] gets one line per [WINDOW_NS] and at most [MAX_MISS_LINES] miss lines per window (the
 * window line counts all misses).
 *
 * Hot path cost (a release build runs this for every drive): per message and per frame a few array stores
 * under one lock, no allocation once warm (frames are recycled from a pool, the 30 s delay minimum is a
 * monotonic deque of primitives, the window samples are fixed arrays). Strings are built only for a line.
 * The render callback must not run on the main looper: DiAuto's listener uses its own thread.
 */
class FrameTrace(private val sink: (String) -> Unit) {

    private class Frame {
        var phoneUs = 0L
        var firstNs = 0L
        var lastNs = 0L
        var bytes = 0
        var linkMs = 0.0
        var ptsUs = -1L
        var renderNs = 0L
    }

    private val lock = Any()
    private var building: Frame? = null

    // Frames recycled instead of allocated (steady state allocates nothing).
    private val free = arrayOfNulls<Frame>(POOL)
    private var freeTop = 0
    private fun acquire(): Frame = if (freeTop > 0) free[--freeTop]!! else Frame()
    private fun release(f: Frame) { if (freeTop < POOL) free[freeTop++] = f }

    /** A FIFO of frames in a fixed ring; the oldest is dropped (released) when it is full. */
    private inner class Ring {
        private val slots = arrayOfNulls<Frame>(MAX_PENDING)
        private var head = 0
        var size = 0; private set
        fun first(): Frame? = if (size == 0) null else slots[head]
        fun addLast(f: Frame) {
            if (size == MAX_PENDING) release(removeFirst()!!)
            slots[(head + size) % MAX_PENDING] = f
            size++
        }
        fun indexOfPts(ptsUs: Long): Int {
            for (i in 0 until size) if (slots[(head + i) % MAX_PENDING]!!.ptsUs == ptsUs) return i
            return -1
        }
        fun removeFirst(): Frame? {
            if (size == 0) return null
            val f = slots[head]; slots[head] = null
            head = (head + 1) % MAX_PENDING; size--
            return f
        }
    }
    private val complete = Ring()
    private val queued = Ring()

    // The smallest (arrival - phone time) in the last BASELINE_NS: a monotonic deque of (arrival ns, µs).
    private val dTime = LongArray(DELAYS)
    private val dVal = LongArray(DELAYS)
    private var dHead = 0
    private var dSize = 0

    private var lastShown: Frame? = null
    private var unshownSinceLast = 0

    // Window sums.
    private var windowStartNs = 0L
    private var phoneFrames = 0
    private var shownFrames = 0
    private var skipped = 0
    private var bytes = 0L
    private var maxPhoneGapMs = 0.0
    private var lastPhoneUs = -1L
    private val linkMs = Samples()
    private val transferMs = Samples()
    private val carMs = Samples()
    private val misses = IntArray(Cause.entries.size)
    private var missLines = 0
    private var missedMs = 0.0

    private class Samples {
        val v = DoubleArray(SAMPLES)
        var n = 0
        fun add(x: Double) { if (n < v.size) v[n++] = x }
        fun clear() { n = 0 }
        fun pct(p: Int): Long {
            if (n == 0) return 0
            val sorted = v.copyOf(n).also { it.sort() }
            return sorted[((n - 1) * p / 100.0).toInt()].toLong()
        }
    }

    enum class Cause { PHONE, LINK, CAR, MIXED }

    fun onMessage(nowNs: Long, flags: Int, size: Int, phoneUs: Long) = synchronized(lock) {
        roll(nowNs)
        bytes += size
        val first = flags and FIRST != 0
        if (first && phoneUs >= 0) {
            building?.let { release(it) } // a frame whose end never came
            building = acquire().also { it.phoneUs = phoneUs; it.firstNs = nowNs; it.lastNs = nowNs; it.bytes = 0
                it.linkMs = 0.0; it.ptsUs = -1L; it.renderNs = 0L }
            phoneFrames++
            if (lastPhoneUs >= 0) maxPhoneGapMs = maxOf(maxPhoneGapMs, (phoneUs - lastPhoneUs) / 1000.0)
            lastPhoneUs = phoneUs
        }
        building?.let { it.lastNs = nowNs; it.bytes += size }
    }

    fun onFrameComplete(arrivalNs: Long) = synchronized(lock) {
        val f = building ?: return@synchronized
        building = null
        val delayUs = f.lastNs / 1000 - f.phoneUs
        pushDelay(f.lastNs, delayUs, arrivalNs)
        f.linkMs = (delayUs - dVal[dHead]) / 1000.0
        linkMs.add(f.linkMs)
        transferMs.add((f.lastNs - f.firstNs) / 1e6)
        complete.addLast(f)
    }

    private fun pushDelay(timeNs: Long, valueUs: Long, nowNs: Long) {
        while (dSize > 0 && dVal[(dHead + dSize - 1) % DELAYS] >= valueUs) dSize--
        if (dSize == DELAYS) { dHead = (dHead + 1) % DELAYS; dSize-- }
        val at = (dHead + dSize) % DELAYS
        dTime[at] = timeNs; dVal[at] = valueUs; dSize++
        while (dSize > 1 && dTime[dHead] < nowNs - BASELINE_NS) { dHead = (dHead + 1) % DELAYS; dSize-- }
    }

    fun onQueued(arrivalNs: Long, ptsUs: Long) = synchronized(lock) {
        // Frames enter the codec in arrival order; one dropped on the way is skipped over.
        var match: Frame? = null
        while (complete.first()?.let { it.lastNs <= arrivalNs + MATCH_SLACK_NS } == true) {
            match?.let { release(it) }
            match = complete.removeFirst()
        }
        match ?: return@synchronized
        match.ptsUs = ptsUs
        queued.addLast(match)
    }

    fun onSkipped(count: Int) = synchronized(lock) {
        skipped += count
        unshownSinceLast += count
    }

    fun onRendered(ptsUs: Long, systemNs: Long) = synchronized(lock) {
        roll(systemNs)
        // The frame is normally the oldest queued one; older ones that never showed are thrown away.
        val at = queued.indexOfPts(ptsUs)
        if (at < 0) return@synchronized
        repeat(at) { release(queued.removeFirst()!!) }
        val f = queued.removeFirst() ?: return@synchronized
        f.renderNs = systemNs
        shownFrames++
        carMs.add((systemNs - f.lastNs) / 1e6)
        val prev = lastShown
        if (prev != null && systemNs > prev.renderNs) {
            val gapMs = (systemNs - prev.renderNs) / 1e6
            if (gapMs >= MISS_NS / 1e6) miss(prev, f, gapMs)
        }
        prev?.let { release(it) }
        lastShown = f
        unshownSinceLast = 0
    }

    private fun miss(a: Frame, b: Frame, gapMs: Double) {
        val phoneGapMs = (b.phoneUs - a.phoneUs) / 1000.0
        val linkGrowthMs = b.linkMs - a.linkMs
        val carLateMs = (b.renderNs - b.lastNs) / 1e6 - (a.renderNs - a.lastNs) / 1e6
        val cause = when {
            phoneGapMs >= gapMs * 0.8 -> Cause.PHONE
            linkGrowthMs >= gapMs * 0.5 -> Cause.LINK
            carLateMs >= gapMs * 0.5 || unshownSinceLast > 0 -> Cause.CAR
            else -> Cause.MIXED
        }
        misses[cause.ordinal]++
        missedMs += gapMs
        if (++missLines > MAX_MISS_LINES) return
        sink("frame miss %d ms cause=%s phone-gap=%d ms link-delay=%d->%d ms car=%d->%d ms thrown-away=%d bytes=%d".format(
            gapMs.toLong(), cause.name.lowercase(), phoneGapMs.toLong(), a.linkMs.toLong(), b.linkMs.toLong(),
            ((a.renderNs - a.lastNs) / 1_000_000), ((b.renderNs - b.lastNs) / 1_000_000), unshownSinceLast, b.bytes))
    }

    private fun roll(nowNs: Long) {
        if (windowStartNs == 0L) windowStartNs = nowNs
        val spanNs = nowNs - windowStartNs
        if (spanNs < WINDOW_NS) return
        val s = spanNs / 1e9
        if (phoneFrames > 0 || shownFrames > 0) {
            sink(("frame window %.1fs phone=%.0ffps shown=%.0ffps thrown-away=%d %dkbps phone-gap-max=%d ms " +
                "link-delay p50=%d p95=%d max=%d ms transfer p95=%d ms car p50=%d p95=%d ms " +
                "misses phone=%d link=%d car=%d mixed=%d (%d ms dark)").format(
                s, phoneFrames / s, shownFrames / s, skipped, (bytes * 8 / 1000 / s).toLong(), maxPhoneGapMs.toLong(),
                linkMs.pct(50), linkMs.pct(95), linkMs.pct(100), transferMs.pct(95), carMs.pct(50), carMs.pct(95),
                misses[0], misses[1], misses[2], misses[3], missedMs.toLong()))
        }
        windowStartNs = nowNs
        phoneFrames = 0; shownFrames = 0; skipped = 0; bytes = 0; maxPhoneGapMs = 0.0; missedMs = 0.0
        linkMs.clear(); transferMs.clear(); carMs.clear(); misses.fill(0); missLines = 0
    }

    companion object {
        /** Android Auto's media fragment flags: bit 0 = first fragment (9 first, 11 whole, 8 middle, 10 last). */
        private const val FIRST = 0x1
        const val WINDOW_NS = 5_000_000_000L
        const val MISS_NS = 100_000_000L
        const val BASELINE_NS = 30_000_000_000L
        const val MAX_MISS_LINES = 5
        private const val MATCH_SLACK_NS = 1_000_000L
        private const val MAX_PENDING = 240
        private const val POOL = 600
        private const val DELAYS = 2048
        private const val SAMPLES = 1024
    }
}
