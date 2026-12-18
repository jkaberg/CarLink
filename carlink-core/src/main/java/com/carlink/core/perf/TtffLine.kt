package com.carlink.core.perf

/**
 * The one `PERF ttff` line a session writes when its first frame is drawn: every step as
 * milliseconds since the trigger (`SystemClock.elapsedRealtime()`, one clock for both processes),
 * `-` for a step that did not happen. Built once per session from stamps taken when each step
 * happened (a store into a preallocated array); nothing here runs per frame.
 *
 * Format for `scripts/perf/analyze.py`: `PERF ttff <engine> key=value ...`, time keys end in `-ms`.
 */
object TtffLine {
    /** A stamp of 0 (never set) or one before [t0] reads as `-`. */
    fun format(engine: String, tags: List<Pair<String, String>>, t0: Long, marks: List<Pair<String, Long>>): String =
        buildString {
            append("PERF ttff ").append(engine)
            for ((k, v) in tags) append(' ').append(k).append('=').append(v.ifEmpty { "-" }.replace(' ', '_'))
            for ((label, at) in marks) {
                append(' ').append(label).append("-ms=")
                if (at <= 0L || at < t0) append('-') else append(at - t0)
            }
        }
}
