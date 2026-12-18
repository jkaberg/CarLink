package com.carlink.core.learn

/**
 * What one projection session's video looked like, summed from the engines' own 5 s windows (no new
 * per-frame work: DiAuto's throughput tick and DiPlay's video stats call in once per window).
 * [verdict] says whether the picture settings asked too much (BAD), had room to spare (CLEAN) or
 * proved nothing (NEUTRAL). Thresholds: docs/perf/ADAPTIVE.md.
 */
class SessionQuality(private val targetFps: Int = 30) {
    var seconds = 0.0; private set
    var windows = 0; private set
    var badWindows = 0; private set
    var fed = 0L; private set
    var dropped = 0L; private set
    var skipped = 0L; private set
    var recoveries = 0; private set
    /** Windows where the decoder's p90 stayed within [CLEAN_DECODE_INTERVALS] frame intervals (CarPlay). */
    private var easyWindows = 0
    private var decodeWindows = 0

    /** Android Auto: DiAuto's window. A bad window dropped 5 % of its frames (or 5 frames), or waited 20 % of it for a free input buffer. */
    fun addAndroidAutoWindow(elapsedMs: Long, rendered: Long, fed: Long, dropped: Long, skipped: Long, inputWaitMs: Long) {
        if (elapsedMs <= 0) return
        seconds += elapsedMs / 1000.0
        windows++
        this.fed += fed; this.dropped += dropped; this.skipped += skipped
        val dropBad = dropped >= 5 || (dropped > 0 && dropped * 20 >= fed)
        if (dropBad || inputWaitMs * 5 >= elapsedMs) badWindows++
    }

    /**
     * CarPlay: DiPlay's window. Bad: the decoder's p90 passed [BAD_DECODE_INTERVALS] frame intervals (it holds a
     * couple of frames itself, so one interval would call every healthy window bad), or the iPhone's frames
     * arrived and under 70 % of them were shown, or the picture needed a recovery.
     */
    fun addCarPlayWindow(windowSeconds: Double, rxFps: Double, shownFps: Double, decodeP90Ms: Int, recoveries: Int) {
        if (windowSeconds <= 0) return
        seconds += windowSeconds
        windows++
        val interval = 1000.0 / targetFps.coerceAtLeast(1)
        fed += (rxFps * windowSeconds).toLong()
        dropped += ((rxFps - shownFps).coerceAtLeast(0.0) * windowSeconds).toLong()
        this.recoveries += recoveries
        val slowDecode = decodeP90Ms >= 0 && decodeP90Ms > BAD_DECODE_INTERVALS * interval
        val lowShown = rxFps >= 0.7 * targetFps && shownFps < 0.7 * rxFps
        if (slowDecode || lowShown || recoveries > 0) badWindows++
        if (decodeP90Ms >= 0) {
            decodeWindows++
            if (decodeP90Ms <= CLEAN_DECODE_INTERVALS * interval) easyWindows++
        }
    }

    enum class Kind { BAD, CLEAN, NEUTRAL }

    data class Verdict(val kind: Kind, val why: String)

    fun verdict(): Verdict {
        if (windows == 0 || seconds < SEVERE_SECONDS) return Verdict(Kind.NEUTRAL, "too short to judge")
        val dropRate = if (fed > 0) dropped.toDouble() / fed else 0.0
        val badShare = badWindows.toDouble() / windows
        val severe = dropRate > 0.10 || badShare > 0.5
        val pct = "%.1f".format(dropRate * 100)
        val bad = dropRate > 0.02 || badShare > 0.20 || recoveries >= 3
        if (bad && (seconds >= BAD_SECONDS || severe)) {
            return Verdict(Kind.BAD, "$pct % of frames lost, ${(badShare * 100).toInt()} % of the time struggling, $recoveries recoveries")
        }
        val easy = decodeWindows == 0 || easyWindows * 100 >= decodeWindows * 95
        if (!bad && seconds >= BAD_SECONDS && dropRate < 0.005 && badWindows == 0 && recoveries == 0 && easy) {
            return Verdict(Kind.CLEAN, "no struggle in ${(seconds / 60).toInt()} min")
        }
        return Verdict(Kind.NEUTRAL, "$pct % of frames lost")
    }

    /** The counts across the ":aa" process boundary (`seconds` in ms). */
    fun encode(): String = "ms=${(seconds * 1000).toLong()};w=$windows;bad=$badWindows;fed=$fed;drop=$dropped;skip=$skipped;rec=$recoveries"

    companion object {
        const val SEVERE_SECONDS = 90.0
        const val BAD_SECONDS = 300.0
        const val BAD_DECODE_INTERVALS = 3.0
        const val CLEAN_DECODE_INTERVALS = 2.5

        fun decode(targetFps: Int, text: String?): SessionQuality {
            val q = SessionQuality(targetFps)
            val m = text.orEmpty().split(';').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) } }.toMap()
            fun l(k: String) = m[k]?.toLongOrNull() ?: 0L
            q.seconds = l("ms") / 1000.0
            q.windows = l("w").toInt(); q.badWindows = l("bad").toInt()
            q.fed = l("fed"); q.dropped = l("drop"); q.skipped = l("skip"); q.recoveries = l("rec").toInt()
            return q
        }
    }
}
