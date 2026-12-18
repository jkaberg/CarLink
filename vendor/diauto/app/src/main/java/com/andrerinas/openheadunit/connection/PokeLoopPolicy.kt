package com.andrerinas.openheadunit.connection

// CarLink: new file, ported from open-headunit's EarlyWakePolicy (PR #958, commit b5617bd5; see
// docs/VENDOR_CHANGES.md).

/** When a credential delivery restarts the wake-poke loop, and how long the loop waits first. */
internal object PokeLoopPolicy {
    /** Ceiling on waiting for the AA listeners before poking anyway, and how often to ask. */
    const val LISTENERS_READY_WAIT_MS = 2_000L
    const val LISTENERS_READY_POLL_MS = 100L

    /** How long a phone that connected by itself is left alone, so the car's hands-free client can take the link first. */
    const val LINK_SETTLE_MS = 700L
    const val LINK_POLL_MS = 100L
    /** Our own dial fails within about 5 s; one that is still up by then reached the phone. */
    const val LINK_WAIT_MS = 6_000L

    enum class LinkWake { POKE, WAIT, SKIP }

    /**
     * What a new Bluetooth link to the awaited phone calls for, [waitedMs] after it came up. A poke under
     * way may be what made the link, or may be about to fail next to it, so its end is awaited.
     */
    fun onLinkUp(phoneArrived: Boolean, pokeInFlight: Boolean, waitedMs: Long): LinkWake = when {
        phoneArrived -> LinkWake.SKIP
        !pokeInFlight -> LinkWake.POKE
        waitedMs < LINK_WAIT_MS -> LinkWake.WAIT
        else -> LinkWake.SKIP
    }

    /**
     * Whether a `triggerPoke()` with a new credential key should replace the running loop.
     *
     * False when the only change is credentials arriving under a loop that started without them:
     * the loop re-reads them every pass, so restarting it throws away its head start and pays the
     * entry wait again.
     */
    fun shouldRestartLoop(
        loopActive: Boolean,
        previousKey: Triple<String, String, String>?,
        newKey: Triple<String, String, String>,
    ): Boolean = when {
        !loopActive -> true
        previousKey == newKey -> false
        previousKey != null && isEmptyKey(previousKey) && !isEmptyKey(newKey) -> false
        else -> true
    }

    private fun isEmptyKey(key: Triple<String, String, String>): Boolean =
        key.first.isEmpty() && key.second.isEmpty() && key.third.isEmpty()
}
