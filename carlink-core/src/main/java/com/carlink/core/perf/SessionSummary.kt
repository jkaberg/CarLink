package com.carlink.core.perf

/**
 * The one `PERF session` line a session writes when it ends, so one grep shows a drive's sessions and each change's
 * effect (docs/perf/EVALUATE.md has the good/bad value for every field). Pure formatting and small accumulators;
 * nothing here runs per frame: the engines feed it once per 5 s window or once per ping.
 *
 * `PERF session <engine> key=value ...`; `-` for a value that was not measured (no ping on USB or CarPlay, no
 * picture, no first frame). Spaces in values become `_`.
 */
object SessionSummary {
    class Facts(
        val engine: String,
        val transport: String,
        val path: String,
        /** From the start request to the end (connecting included). */
        val wallMs: Long,
        val end: String,
        /** Trigger to first drawn frame, -1 = none. */
        val ttffMs: Long,
        /** Seconds of video the engine's windows covered (the picture's own time). */
        val videoSeconds: Double,
        /** Median of the windows' shown frames per second, -1 = no window. */
        val fpsP50: Double,
        val fed: Long,
        val dropped: Long,
        val skipped: Long,
        val recoveries: Int,
        val badWindows: Int,
        val windows: Int,
        val underruns: Int,
        val audioSeconds: Int,
        val ping: Ping?,
        val picture: String,
        /** Settings › Display › Safe picture: off, safe or software. */
        val safe: String,
        val audio: String,
        val expSession: Long,
        val exp: String,
    )

    /** One session's head unit ping: round trips over all answers, and what went unanswered. */
    class Ping(val p50: Int, val p95: Int, val max: Int, val answered: Int, val unanswered: Int, val wouldTimeout: Int, val fired: Int)

    fun format(f: Facts): String = buildString {
        append("PERF session ").append(f.engine)
        kv("transport", f.transport); kv("path", f.path)
        kv("dur-s", f.wallMs.takeIf { it >= 0 }?.let { (it / 1000).toString() })
        kv("end", f.end)
        kv("ttff-ms", f.ttffMs.takeIf { it >= 0 }?.toString())
        kv("video-s", f.videoSeconds.takeIf { it > 0 }?.let { it.toLong().toString() })
        kv("fps-p50", f.fpsP50.takeIf { it >= 0 }?.let { "%.0f".format(java.util.Locale.ROOT, it) })
        kv("fed", f.fed.takeIf { f.windows > 0 }?.toString())
        kv("dropped", f.dropped.takeIf { f.windows > 0 }?.toString())
        kv("lost-pct", if (f.windows > 0 && f.fed > 0) "%.2f".format(java.util.Locale.ROOT, f.dropped * 100.0 / f.fed) else null)
        kv("skipped", f.skipped.takeIf { f.windows > 0 }?.toString())
        kv("recoveries", f.recoveries.takeIf { f.windows > 0 }?.toString())
        kv("bad-windows", if (f.windows > 0) "${f.badWindows}/${f.windows}" else null)
        kv("underruns", f.underruns.toString())
        kv("audio-s", f.audioSeconds.toString())
        kv("ping-rtt-p50", f.ping?.takeIf { it.answered > 0 }?.p50?.toString())
        kv("ping-rtt-p95", f.ping?.takeIf { it.answered > 0 }?.p95?.toString())
        kv("ping-rtt-max", f.ping?.takeIf { it.answered > 0 }?.max?.toString())
        kv("ping-unanswered", f.ping?.unanswered?.toString())
        kv("ping-would-timeout", f.ping?.wouldTimeout?.toString())
        kv("ping-timeouts", f.ping?.fired?.toString())
        kv("picture", f.picture); kv("safe-picture", f.safe); kv("audio-buffer", f.audio); kv("exp-session", f.expSession.toString())
        // The experiments token last: it is long and ends the line.
        append(' ').append(f.exp.ifBlank { "exp=none" }.replace(' ', '_'))
    }

    private fun StringBuilder.kv(key: String, value: String?) {
        append(' ').append(key).append('=').append(value?.takeIf { it.isNotEmpty() }?.replace(' ', '_') ?: "-")
    }

    /** Values added once per window or per ping; the percentile is nearest-rank over what was added. Thread-safe. */
    class Series(private var capacity: Int = 256) {
        private var values = DoubleArray(capacity)
        private var size = 0
        @Synchronized fun add(x: Double) {
            if (size == values.size) values = values.copyOf(values.size * 2)
            values[size++] = x
        }
        @Synchronized fun count(): Int = size
        @Synchronized fun clear() { size = 0 }
        /** [p] percent, or -1.0 when empty. */
        @Synchronized fun percentile(p: Int): Double {
            if (size == 0) return -1.0
            val sorted = values.copyOf(size).also { it.sort() }
            return sorted[((p * size + 99) / 100 - 1).coerceIn(0, size - 1)]
        }
    }

    /** Round trips in 1 ms buckets up to [LIMIT_MS] (the last bucket holds anything slower). Thread-safe. */
    class RttHistogram {
        private val counts = IntArray(LIMIT_MS + 1)
        private var total = 0
        private var max = 0
        private var unanswered = 0
        private var wouldTimeout = 0
        private var fired = 0

        @Synchronized fun add(rttMs: Long) {
            val r = rttMs.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
            counts[r.coerceAtMost(LIMIT_MS)]++
            total++
            if (r > max) max = r
        }

        @Synchronized fun window(unansweredPings: Int, wouldTimeoutWindows: Int, firedTeardowns: Int) {
            unanswered += unansweredPings; wouldTimeout += wouldTimeoutWindows; fired += firedTeardowns
        }

        /** Null when no ping was sent at all. */
        @Synchronized fun summary(): Ping? {
            if (total == 0 && unanswered == 0 && wouldTimeout == 0 && fired == 0) return null
            fun rank(p: Int): Int {
                if (total == 0) return 0
                val want = (p * total + 99) / 100
                var seen = 0
                for (i in counts.indices) { seen += counts[i]; if (seen >= want) return i }
                return LIMIT_MS
            }
            return Ping(rank(50), rank(95), max, total, unanswered, wouldTimeout, fired)
        }

        @Synchronized fun clear() { counts.fill(0); total = 0; max = 0; unanswered = 0; wouldTimeout = 0; fired = 0 }

        companion object { const val LIMIT_MS = 2000 }
    }

    /** `:aa` sends its side of the line to the main process inside the quality detail: `key=value;...`. */
    fun encodeAa(fpsP50: Double, ttffMs: Long, ping: Ping?, underruns: Int, audioSeconds: Int, multiplier: Int?): String = buildString {
        append("fps=").append("%.1f".format(java.util.Locale.ROOT, fpsP50))
        append(";ttff=").append(ttffMs)
        append(";ur=").append(underruns).append(";as=").append(audioSeconds)
        if (multiplier != null) append(";abuf=").append(multiplier)
        if (ping != null) append(";p50=").append(ping.p50).append(";p95=").append(ping.p95).append(";pmax=").append(ping.max)
            .append(";pn=").append(ping.answered).append(";pun=").append(ping.unanswered)
            .append(";pwt=").append(ping.wouldTimeout).append(";pfire=").append(ping.fired)
    }

    fun decodeAa(text: String?): Map<String, String> =
        text.orEmpty().split(';').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) } }.toMap()

    fun pingOf(m: Map<String, String>): Ping? {
        val answered = m["pn"]?.toIntOrNull() ?: return null
        return Ping(m["p50"]?.toIntOrNull() ?: 0, m["p95"]?.toIntOrNull() ?: 0, m["pmax"]?.toIntOrNull() ?: 0, answered,
            m["pun"]?.toIntOrNull() ?: 0, m["pwt"]?.toIntOrNull() ?: 0, m["pfire"]?.toIntOrNull() ?: 0)
    }
}
