package com.carlink.core.learn

import com.carlink.core.connection.AaResolution
import com.carlink.core.connection.PicturePolicy
import com.carlink.core.connection.PictureChoice
import com.carlink.core.core.Engine

/**
 * Automatic picture as a ladder of rungs below [PicturePolicy]'s choice, which is rung 0 and the ceiling:
 * a rung never asks for more than the policy allows.
 *
 * - Android Auto: 60 to 30 fps, then each smaller resolution (1080p, 720p, 480p) at 30 fps.
 * - CarPlay: 60 to 30 fps, then HEVC to H.264, then each smaller scale (100, 75, 50 %).
 *
 * The rung is applied at session start only; no protocol changes picture size or fps mid-session.
 */
object PictureLadder {
    class Rung(val choice: PictureChoice, val label: String)

    fun rungs(engine: Engine, ceiling: PictureChoice): List<Rung> = when (engine) {
        Engine.ANDROID_AUTO -> androidAuto(ceiling)
        Engine.CARPLAY -> carPlay(ceiling)
    }

    private fun androidAuto(ceiling: PictureChoice): List<Rung> {
        val res = ceiling.aaResolved ?: return listOf(Rung(ceiling, "engine's own picture"))
        val out = ArrayList<Rung>()
        var current = ceiling
        var resolution = res
        fun label(c: PictureChoice, r: AaResolution) = "${r.label} ${c.aaFps} fps"
        out += Rung(current, label(current, resolution))
        if (current.aaFps > 30) {
            current = current.copy(aaFps = 30)
            out += Rung(current, label(current, resolution))
        }
        for (lower in AaResolution.entries.filter { it < res }.reversed()) {
            resolution = lower
            current = current.copy(aaResolutionId = lower.id, aaFps = minOf(current.aaFps, 30))
            out += Rung(current, label(current, lower))
        }
        return out
    }

    private fun carPlay(ceiling: PictureChoice): List<Rung> {
        val out = ArrayList<Rung>()
        var current = ceiling
        fun label(c: PictureChoice) = "${c.carPlayScalePercent} % ${c.carPlayFps} fps" + if (c.carPlayHevc == true) " HEVC" else ""
        out += Rung(current, label(current))
        if (current.carPlayFps > 30) { current = current.copy(carPlayFps = 30); out += Rung(current, label(current)) }
        if (current.carPlayHevc == true) { current = current.copy(carPlayHevc = false); out += Rung(current, label(current)) }
        for (scale in PicturePolicy.CARPLAY_SCALES.filter { it < ceiling.carPlayScalePercent }) {
            current = current.copy(carPlayScalePercent = scale)
            out += Rung(current, label(current))
        }
        return out
    }
}

/** The per car, phone and path memory behind [PictureLadder]. */
class LadderMemory(private val store: LearnedStore, private val now: () -> Long = System::currentTimeMillis) {
    class Failure(val count: Int, val lastMs: Long)

    class State(val offset: Int = 0, val clean: Int = 0, val failures: Map<Int, Failure> = emptyMap(), val why: String = "") {
        fun encode(): String = "$offset;$clean;" + failures.entries.joinToString(",") { "${it.key}:${it.value.count}:${it.value.lastMs}" } +
            ";" + why.replace(';', ',').replace('\n', ' ')
    }

    fun state(key: String): State {
        val raw = store.get(PREFIX + key) ?: return State()
        val p = raw.split(';', limit = 4)
        val failures = p.getOrNull(2).orEmpty().split(',').mapNotNull {
            val f = it.split(':')
            val r = f.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
            r to Failure(f.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null, f.getOrNull(2)?.toLongOrNull() ?: return@mapNotNull null)
        }.toMap()
        return State(p.getOrNull(0)?.toIntOrNull() ?: 0, p.getOrNull(1)?.toIntOrNull() ?: 0, failures, p.getOrNull(3).orEmpty())
    }

    /** The rung to apply this session, within [rungCount]. */
    fun offset(key: String, rungCount: Int): Int = state(key).offset.coerceIn(0, (rungCount - 1).coerceAtLeast(0))

    private fun pinned(state: State, rung: Int): Boolean =
        state.failures[rung]?.let { it.count >= 2 && now() - it.lastMs < PIN_MILLIS } == true

    /**
     * Moves the memory by one session's [verdict] at the rung it ran on ([applied] of [labels]).
     * At most one rung. Returns the new state; its `why` is the "chosen because" line.
     */
    fun record(key: String, applied: Int, labels: List<String>, verdict: SessionQuality.Verdict): State {
        val cur = state(key)
        val last = labels.size - 1
        val next = when (verdict.kind) {
            SessionQuality.Kind.BAD -> {
                val failures = cur.failures + (applied to Failure((cur.failures[applied]?.count ?: 0) + 1, now()))
                if (applied >= last) State(applied, 0, failures, "Lowest picture (${labels[applied]}) still struggled (${verdict.why}); try Safe picture in Settings")
                else State(applied + 1, 0, failures, "Picture lowered to ${labels[applied + 1]}: the last session ran ${labels[applied]} with ${verdict.why}")
            }
            SessionQuality.Kind.CLEAN -> {
                val clean = cur.clean + 1
                if (clean >= CLEAN_TO_RISE && applied > 0 && !pinned(cur, applied - 1)) {
                    State(applied - 1, 0, cur.failures, "Picture raised to ${labels[applied - 1]}: $CLEAN_TO_RISE clean sessions at ${labels[applied]}")
                } else State(applied.coerceAtMost(last), if (clean >= CLEAN_TO_RISE) 0 else clean, cur.failures,
                    "Picture stays ${labels[applied]}: $clean clean session(s)" + if (applied > 0 && pinned(cur, applied - 1)) ", higher rung failed twice" else "")
            }
            SessionQuality.Kind.NEUTRAL -> return cur
        }
        store.put(PREFIX + key, next.encode())
        return next
    }

    companion object {
        const val PREFIX = "pic|"
        const val CLEAN_TO_RISE = 3
        const val PIN_MILLIS = 30L * 24 * 60 * 60 * 1000
    }
}
