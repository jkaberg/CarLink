package com.andrerinas.openheadunit.decoder

// CarLink: new file (docs/VENDOR_CHANGES.md).

/**
 * Show times for a session that releases every decoded frame (`aa-ack-after-decode`), so a burst does not
 * queue up at the compositor. Released without a time, frames wait there one refresh each, up to four deep
 * on a DiLink 3 Tang. With a time close to now, the compositor drops a frame as soon as the next one is due
 * too ([android.media.MediaCodec.releaseOutputBuffer] with a timestamp).
 *
 * A frame is shown now, or one refresh after the one before it; never later than one refresh from now. So
 * two frames decoded together both show, and of a longer burst the first and the newest do.
 */
internal class NewestPicturePacer(refreshRate: Float) {
    private val interval = (1_000_000_000.0 / (refreshRate.takeIf { it.isFinite() && it in 24f..240f } ?: 60f)).toLong()
    private var last = 0L

    /** True when the last frame given a time took the place of the one before it. */
    var replaced = false
        private set

    /** When to show a frame decoded at [now] (System.nanoTime). */
    fun showAt(now: Long): Long {
        val at = maxOf(now, minOf(last + interval, now + interval))
        // Closer than half a refresh to the one before it: both are due at the same refresh.
        replaced = at - last < interval / 2
        last = at
        return at
    }
}
