package com.andrerinas.openheadunit.aap

// CarLink: new file. The video focus gain waits for the surface instead of the read loop waiting for it.

import java.util.concurrent.atomic.AtomicBoolean

/**
 * The phone is told it may project (the video focus gain) only once there is a surface to draw on,
 * but the read loop, TLS and service discovery no longer wait for that surface. When the video
 * channel is set up before the surface exists, the gain is owed: [onSetup] says "send it now" or
 * records it, and [onSurface] pays it the moment the surface comes up. Either order, the gain is
 * sent exactly once and never lost; a new transport (a new session) starts with nothing owed.
 */
class DeferredVideoFocus {
    private val owed = AtomicBoolean(false)

    /** The video channel was set up. True: send the gain now. False: it is owed until [onSurface]. */
    fun onSetup(surfaceUp: () -> Boolean): Boolean {
        if (surfaceUp()) return true
        owed.set(true)
        // The surface may have come up between the check and the flag: take the debt back if so.
        return surfaceUp() && owed.compareAndSet(true, false)
    }

    /** The surface is up. True when a gain was owed and must be sent now. */
    fun onSurface(): Boolean = owed.compareAndSet(true, false)

    fun reset() = owed.set(false)
}
