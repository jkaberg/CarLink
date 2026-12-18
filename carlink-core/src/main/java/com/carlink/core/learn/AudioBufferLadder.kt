package com.carlink.core.learn

/**
 * The audio buffer size as a short ladder, moved by underruns (`AudioTrack.getUnderrunCount`). A bigger
 * buffer is a higher index. One step up when a stream underran more than [UP_PER_MINUTE] times a minute;
 * one step down after [DOWN_AFTER_SECONDS] of streams without an underrun, never below [floorIndex].
 * One step per stream, so a single bad minute or a single quiet one cannot swing it.
 */
class AudioBufferLadder(val levelCount: Int, val defaultIndex: Int, val floorIndex: Int = 0) {
    data class State(val index: Int, val cleanSeconds: Int = 0) {
        fun encode() = "$index,$cleanSeconds"
    }

    fun initial() = State(defaultIndex)

    fun decode(text: String?): State {
        val p = text?.split(',').orEmpty()
        val index = p.getOrNull(0)?.toIntOrNull() ?: return initial()
        return State(index.coerceIn(floorIndex, levelCount - 1), (p.getOrNull(1)?.toIntOrNull() ?: 0).coerceAtLeast(0))
    }

    fun next(state: State, underruns: Int, streamSeconds: Double): State {
        if (streamSeconds < MIN_STREAM_SECONDS) return state
        val perMinute = underruns * 60.0 / streamSeconds
        return when {
            perMinute > UP_PER_MINUTE -> State((state.index + 1).coerceAtMost(levelCount - 1), 0)
            underruns > 0 -> state.copy(cleanSeconds = 0)
            else -> {
                val clean = state.cleanSeconds + streamSeconds.toInt()
                if (clean >= DOWN_AFTER_SECONDS && state.index > floorIndex) State(state.index - 1, 0) else state.copy(cleanSeconds = clean)
            }
        }
    }

    companion object {
        const val MIN_STREAM_SECONDS = 20.0
        const val UP_PER_MINUTE = 2.0
        const val DOWN_AFTER_SECONDS = 600

        /** Android Auto's latency multiplier: 2x, 4x, 8x (8x, DiAuto's own, until streams prove it too big). */
        val ANDROID_AUTO = AudioBufferLadder(3, 2)
        val ANDROID_AUTO_MULTIPLIERS = intArrayOf(2, 4, 8)
        /** CarPlay's wireless music buffer: DiPlay's default, then its most stable preset. Never below the default. */
        val CARPLAY = AudioBufferLadder(2, 0, 0)
    }
}
