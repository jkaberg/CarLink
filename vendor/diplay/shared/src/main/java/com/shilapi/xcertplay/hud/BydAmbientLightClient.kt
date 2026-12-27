package com.shilapi.xcertplay.hud

import android.content.Context
import android.util.Log
import com.carlink.byd.BydCar
import com.carlink.byd.BydCarApi
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Async API for UI/music callers. All car reads, writes and restore waits run on its executor. */
internal class BydAmbientLightClient(context: Context, private val car: BydCarApi = BydCar) : AutoCloseable {
    data class State(val frontColor: Int, val backColor: Int, val frontBrightness: Int, val backBrightness: Int, val area: Int)
    enum class Phase { IDLE, STARTING, ACTIVE, RESTORING, FAILED, CLOSED }
    data class Status(val phase: Phase, val generation: Long, val lastError: String? = null)
    /** The lamp after one apply; [held] when nothing was written because the lamp changed outside DiPlay. */
    data class Applied(val state: State, val held: Boolean)

    private val app = context.applicationContext
    private val executor = ScheduledThreadPoolExecutor(1) { r -> Thread(r, "diplay-ambient-light").apply { isDaemon = true } }
    private val generation = AtomicLong(0)
    @Volatile private var status = Status(Phase.IDLE, 0)
    private var lamp: BydAmbientLamp? = null // executor
    private var pending: Pending? = null
    private var lastApplyAtNanos = 0L
    @Volatile private var closed = false

    private data class Pending(val generation: Long, val area: Int, val color: Int, val brightness: Int, val future: CompletableFuture<Applied>)

    fun status(): Status = status

    fun read(): CompletableFuture<State> = submit {
        val ticket = generation.get()
        val result = onLamp(ticket) { it.read() }.state()
        check(ticket == generation.get()) { "stale-generation" }
        result
    }

    /** Takes the sole restoration snapshot for this session; it is never refreshed by later applies. */
    fun begin(restoreSeed: State? = null): CompletableFuture<State> = submit {
        require(restoreSeed == null || BydAmbientLightPolicy.validSnapshot(restoreSeed.snapshot())) { "invalid-restore-seed" }
        check(status.phase == Phase.IDLE || status.phase == Phase.FAILED) { "session-already-active" }
        val ticket = generation.incrementAndGet()
        status = Status(Phase.STARTING, ticket)
        try {
            // CarLink: a process that died mid-session could not restore; its original outranks what the lamp shows now.
            val seed = restoreSeed?.snapshot() ?: unrestored()
            val result = onLamp(ticket) { it.begin(seed) }
            keep(result)
            status = Status(Phase.ACTIVE, ticket)
            result.state()
        } catch (t: Throwable) {
            fail(ticket, safe(t)); throw t
        }
    }

    /** Latest-value queue, capped at 5 Hz. A replaced apply completes with CancellationException. */
    fun apply(area: Int, color: Int, rawBrightness: Int): CompletableFuture<Applied> {
        require(BydAmbientLightPolicy.validApply(area, color, rawBrightness))
        val result = CompletableFuture<Applied>()
        val ticket = generation.get()
        executor.execute {
            if (closed || status.phase != Phase.ACTIVE || ticket != generation.get()) {
                result.completeExceptionally(IllegalStateException("ambient-session-not-active")); return@execute
            }
            pending?.future?.completeExceptionally(java.util.concurrent.CancellationException("superseded-by-newer-apply"))
            pending = Pending(ticket, area, color, rawBrightness, result)
            val elapsed = System.nanoTime() - lastApplyAtNanos
            val delayNanos = (200_000_000L - elapsed).coerceAtLeast(0)
            executor.schedule({ flushApply(ticket) }, delayNanos, TimeUnit.NANOSECONDS)
        }
        return result
    }

    /**
     * The lamp as read now becomes the value the next apply is compared with, which ends a hold
     * (#1332). Runs on the executor like [apply], never in the middle of another operation.
     */
    fun rebase(): CompletableFuture<Unit> {
        val result = CompletableFuture<Unit>()
        val ticket = generation.get()
        executor.execute {
            if (closed || status.phase != Phase.ACTIVE || ticket != generation.get()) {
                result.completeExceptionally(IllegalStateException("ambient-session-not-active")); return@execute
            }
            try {
                onLamp(ticket) { it.rebase() }
                result.complete(Unit)
            } catch (t: Throwable) {
                result.completeExceptionally(t)
                fail(ticket, safe(t))
            }
        }
        return result
    }

    /** Restoration is never coalesced or dropped; queued cosmetic applies are discarded first. */
    fun stop(): CompletableFuture<State?> = submit {
        val ticket = generation.get()
        pending?.future?.completeExceptionally(java.util.concurrent.CancellationException("session-stopping")); pending = null
        if (status.phase != Phase.ACTIVE && status.phase != Phase.FAILED) {
            release(); status = Status(Phase.IDLE, ticket); return@submit null
        }
        status = Status(Phase.RESTORING, ticket)
        try {
            // CarLink: a clean restore also drops the saved original, or the next session would write it back.
            val restored = synchronized(lampLock) { lamp?.stop()?.also { forget() } }?.state()
            release()
            status = Status(Phase.IDLE, ticket)
            restored
        } catch (t: Throwable) {
            release()
            status = Status(Phase.FAILED, ticket, safe(t))
            throw t
        }
    }

    /** Ends a begun session at raw brightness 1, preserving its current colors and area. */
    fun stopAtMinimum(): CompletableFuture<State?> {
        val ticket = generation.get()
        return submit {
            check(ticket == generation.get()) { "stale-generation" }
            pending?.future?.completeExceptionally(java.util.concurrent.CancellationException("session-stopping"))
            pending = null
            if (status.phase != Phase.ACTIVE && status.phase != Phase.FAILED) {
                release()
                status = Status(Phase.IDLE, ticket)
                return@submit null
            }
            status = Status(Phase.RESTORING, ticket)
            try {
                val minimum = onLamp(ticket) { it.stopAtMinimum() }.state()
                check(minimum.frontBrightness == 1 && minimum.backBrightness == 1) { "minimum-not-confirmed" }
                check(ticket == generation.get()) { "stale-generation" }
                release()
                status = Status(Phase.IDLE, ticket)
                minimum
            } catch (t: Throwable) {
                // An uncommitted minimum transaction writes the original back.
                release()
                if (ticket == generation.get()) status = Status(Phase.FAILED, ticket, safe(t))
                throw t
            }
        }
    }

    /** Invalidates outstanding work without restarting; [release] restores the lamp. */
    fun cancelGeneration(): CompletableFuture<Unit> {
        val next = generation.incrementAndGet()
        return submit {
        pending?.future?.completeExceptionally(java.util.concurrent.CancellationException("stale-generation")); pending = null
        if (status.phase == Phase.ACTIVE || status.phase == Phase.RESTORING) status = Status(Phase.RESTORING, next)
        release()
        status = Status(Phase.IDLE, next)
        Unit
        }
    }

    private fun flushApply(ticket: Long) {
        val command = pending ?: return
        if (command.generation != ticket || ticket != generation.get() || status.phase != Phase.ACTIVE) {
            pending = null
            command.future.completeExceptionally(java.util.concurrent.CancellationException("stale-generation"))
            return
        }
        pending = null
        try {
            val applied = onLamp(ticket) { it.apply(command.area, command.color, command.brightness) }
            lastApplyAtNanos = System.nanoTime()
            // A held lamp may show values outside DiPlay's range; they are only reported, never written.
            val state = applied.lamp.state()
            if (ticket == generation.get()) command.future.complete(Applied(state, applied.held))
            else command.future.completeExceptionally(java.util.concurrent.CancellationException("stale-generation"))
        } catch (t: Throwable) {
            command.future.completeExceptionally(t)
            fail(ticket, safe(t))
        }
    }

    private fun <T> submit(block: () -> T): CompletableFuture<T> {
        val f = CompletableFuture<T>()
        if (closed) { f.completeExceptionally(IllegalStateException("client-closed")); return f }
        executor.execute { try { f.complete(block()) } catch (t: Throwable) { f.completeExceptionally(t) } }
        return f
    }

    /** One operation on the lamp; [lampLock] keeps two clients (a support check, a session) from writing at once. */
    private fun <T> onLamp(ticket: Long, block: (BydAmbientLamp) -> T): T {
        check(ticket == generation.get() && !closed) { "stale-generation" }
        return synchronized(lampLock) {
            val owned = lamp ?: BydAmbientLamp(car).also { lamp = it }
            // CarLink: only a lamp this client changed and has now restored drops the saved original; a plain read
            // (the support check) must not wipe another session's crash backup.
            val changed = owned.original != null
            try { block(owned) } finally { if (changed && owned.original == null) forget() }
        }
    }

    private fun fail(ticket: Long, reason: String) {
        if (generation.get() != ticket) return
        status = Status(Phase.FAILED, ticket, reason)
        runCatching { release() }
        Log.w("DiPlay-Ambient", "lamp failed: $reason")
    }

    /** Drops the lamp, writing its original back first; kept in [PREFS] when that fails. */
    private fun release() {
        val owned = lamp ?: return
        synchronized(lampLock) {
            val pending = owned.original != null
            if (runCatching { owned.stop() }.isSuccess && pending) forget()
        }
        lamp = null
    }

    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keep(s: BydAmbientLightPolicy.Snapshot) {
        prefs().edit().putString(KEY_ORIGINAL, "${s.frontColor},${s.backColor},${s.frontBrightness},${s.backBrightness},${s.area}").commit()
    }

    private fun forget() {
        if (prefs().contains(KEY_ORIGINAL)) prefs().edit().remove(KEY_ORIGINAL).apply()
    }

    private fun unrestored(): BydAmbientLightPolicy.Snapshot? {
        val fields = prefs().getString(KEY_ORIGINAL, null)?.split(',')?.mapNotNull { it.toIntOrNull() } ?: return null
        if (fields.size != 5) return null
        return BydAmbientLightPolicy.Snapshot(fields[0], fields[1], fields[2], fields[3], fields[4])
            .takeIf(BydAmbientLightPolicy::validSnapshot)
    }

    private fun State.snapshot() = BydAmbientLightPolicy.Snapshot(frontColor, backColor, frontBrightness, backBrightness, area)

    private fun BydAmbientLightPolicy.Snapshot.state() = State(frontColor, backColor, frontBrightness, backBrightness, area)

    private fun safe(t: Throwable): String = (t.cause ?: t).let { "${it.javaClass.simpleName}:${it.message.orEmpty()}" }.take(140)

    override fun close() {
        if (closed) return
        generation.incrementAndGet()
        // Graceful stop is queued before the executor is shut down; all API methods remain nonblocking.
        stop().whenComplete { _, _ ->
            closed = true
            status = Status(Phase.CLOSED, generation.get())
            executor.shutdown()
        }
    }

    private companion object {
        val lampLock = Any()
        const val PREFS = "carlink_byd_ambient"
        const val KEY_ORIGINAL = "original"
    }
}
