package com.andrerinas.openheadunit.hud

import java.util.concurrent.atomic.AtomicReference

/** A one-slot mailbox: slow outputs skip obsolete complete snapshots without blocking the input. */
internal class LatestNavigationOutput(private val nanoTime: () -> Long = System::nanoTime) {
    private val latest = AtomicReference<BydGuidance?>()
    fun update(value: BydGuidance?) { latest.set(value) }
    fun current(): BydGuidance? = latest.get()?.takeIf { nanoTime() - it.updatedNs < STALE_AFTER_NS }

    companion object {
        /**
         * CarLink: upstream PR #60, was 30 s: phones on the older turn messages repeat an unchanged turn only
         * every 50-62 s on a long straight, and the arrow vanished. Route end and disconnect clear by themselves.
         */
        const val STALE_AFTER_NS = 180_000_000_000L
    }
}
