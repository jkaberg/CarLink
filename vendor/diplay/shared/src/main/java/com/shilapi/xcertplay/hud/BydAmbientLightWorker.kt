package com.shilapi.xcertplay.hud

import com.carlink.byd.BydCar
import com.carlink.byd.BydCarApi

/** CarLink: the reply line of the car music rhythm helper (BydCarMusicRhythm). */
internal object BydAmbientLightWorkerProtocol {
    /**
     * The one-line reply in [output]. On BYD firmware with its hotfix framework (DiLink 5 on a 2024 Tang),
     * app_process prints "HotFixRoot: … -> patchMetaFile:…" on stdout as it sets up BYD's SDK, before
     * the first reply; only the last line is the helper's.
     */
    fun reply(output: String?): String? = output?.lines()?.lastOrNull { it.isNotBlank() }?.trim()
}

/**
 * The interior lamp through the BYD SDK in this process (CarLink; upstream ran these calls in an app_process tool
 * under the adb shell). It touches only the features in [BydAmbientLightPolicy] and keeps the lamp as it was at
 * [begin]: a failed operation writes that back. Blocking, not thread-safe: [BydAmbientLightClient] serializes calls.
 */
internal class BydAmbientLamp(private val car: BydCarApi = BydCar) {
    /** The lamp after one apply; [held] when nothing was written because the lamp changed outside DiPlay. */
    data class Applied(val lamp: BydAmbientLightPolicy.Snapshot, val held: Boolean)

    /** The lamp to write back; null before [begin] and once it is back. */
    var original: BydAmbientLightPolicy.Snapshot? = null
        private set
    // The lamp as this session last left it; set at begin, before any write (#1332).
    private var hold: BydAmbientLampHold.State? = null
    private var lastSetNanos = 0L

    /** [seed] is an original from an earlier session; without one the lamp as it is now is the original. */
    fun begin(seed: BydAmbientLightPolicy.Snapshot?): BydAmbientLightPolicy.Snapshot {
        check(original == null) { "already-begun" }
        val (snapshot, baseline) = beginWithBaseline(seed, ::read, ::readRaw)
        original = snapshot
        hold = baseline
        return snapshot
    }

    /** The lamp as read now becomes the value applies are compared with, ending any hold. */
    fun rebase() = restoringOnFailure {
        check(original != null) { "begin-required" }
        hold = BydAmbientLampHold.State(readRaw())
    }

    fun apply(area: Int, color: Int, brightness: Int): Applied = restoringOnFailure {
        val saved = checkNotNull(original) { "begin-required" }
        val begun = checkNotNull(hold) { "begin-required" }
        // A held reply leaves lastSetNanos alone: nothing was written, so the spacing counts from the last write.
        val wait = (BydAmbientLightPolicy.MIN_APPLY_INTERVAL_MILLIS * 1_000_000 - (System.nanoTime() - lastSetNanos)) / 1_000_000
        if (wait > 0) Thread.sleep(wait)
        // Unchecked: a warning may show values outside DiPlay's range, and those hold too.
        val (next, applied) = applyOrHold(begun, System.nanoTime() / 1_000_000, ::readRaw, saved) {
            val result = set(color, brightness, area)
            lastSetNanos = System.nanoTime()
            check(result == 0) { "set-result-$result" }
            awaitReadback { r -> when (area) {
                1 -> r.frontColor == color && r.frontBrightness == brightness && r.area == area
                2 -> r.backColor == color && r.backBrightness == brightness && r.area == area
                else -> r.frontColor == color && r.backColor == color && r.frontBrightness == brightness &&
                    r.backBrightness == brightness && r.area == area
            } }
            read()
        }
        hold = next
        applied
    }

    /** Ends the session at minimum brightness instead of the original. */
    fun stopAtMinimum(): BydAmbientLightPolicy.Snapshot = restoringOnFailure {
        check(original != null) { "begin-required" }
        val current = read()
        val target = BydAmbientLightPolicy.minimumTarget(current)
        for (step in BydAmbientLightPolicy.minimumSteps(current)) {
            val values = step.values
            if (values != null) {
                check(set(values.color, values.rawBrightness, values.area) == 0) { "minimum-set-failed" }
                awaitReadback { read -> when (values.area) {
                    1 -> read.frontColor == target.frontColor && read.frontBrightness == 1 &&
                        read.backColor == current.backColor && read.area == 1
                    2 -> read.frontColor == target.frontColor && read.frontBrightness == 1 &&
                        read.backColor == target.backColor && read.backBrightness == 1 && read.area == 2
                    else -> false
                } }
            } else {
                check(setArea(requireNotNull(step.areaOnly)) == 0) { "minimum-area-failed" }
                awaitReadback { it == target }
            }
        }
        val minimum = awaitReadback { it == target }
        // Commit only after both zones and the original current area read back.
        original = null
        minimum
    }

    /** Writes the original back and returns the lamp as read; null when there is nothing to restore. */
    fun stop(): BydAmbientLightPolicy.Snapshot? {
        val saved = original ?: return null
        restore(saved)
        original = null
        return read()
    }

    private inline fun <T> restoringOnFailure(block: () -> T): T = try {
        block()
    } catch (failure: Throwable) {
        // A failed restore keeps the original for the next stop.
        runCatching { stop() }
        throw failure
    }

    private fun restore(snapshot: BydAmbientLightPolicy.Snapshot) {
        for (step in BydAmbientLightPolicy.restoreSteps(snapshot)) {
            val v = step.values
            if (v != null) check(set(v.color, v.rawBrightness, v.area) == 0) { "restore-set-failed" }
            else check(setArea(step.areaOnly!!) == 0) { "restore-area-failed" }
            awaitReadback { r -> when {
                v?.area == 1 -> r.frontColor == v.color && r.frontBrightness == v.rawBrightness && r.area == 1
                v?.area == 2 -> r.backColor == v.color && r.backBrightness == v.rawBrightness && r.area == 2
                v?.area == 3 -> r.frontColor == snapshot.frontColor && r.backColor == snapshot.backColor &&
                    r.frontBrightness == snapshot.frontBrightness && r.backBrightness == snapshot.backBrightness && r.area == 3
                step.areaOnly != null -> r.area == step.areaOnly
                else -> false
            } }
        }
        awaitReadback { it == snapshot }
    }

    private fun awaitReadback(predicate: (BydAmbientLightPolicy.Snapshot) -> Boolean): BydAmbientLightPolicy.Snapshot {
        val until = System.nanoTime() + 1_500_000_000L
        var last: BydAmbientLightPolicy.Snapshot? = null
        while (System.nanoTime() < until) {
            last = read()
            if (predicate(last)) return last
            Thread.sleep(BydAmbientLightPolicy.READBACK_POLL_MILLIS)
        }
        error("readback-timeout:$last")
    }

    private fun id(name: String): Int = checkNotNull(car.fid("Setting.$name")) { "no-feature-$name" }

    private fun get(name: String): Int = checkNotNull(car.getInt(BydAmbientLightPolicy.TYPE, id(name))) { "no-answer" }

    /** The lamp as the car reports it, unchecked. */
    private fun readRaw(): BydAmbientLightPolicy.Snapshot {
        check(get("SET_HAS_INTERIOR_ATMOSPHERE_LAMP") == 1) { "lamp-not-supported" }
        return BydAmbientLightPolicy.Snapshot(get("SET_IAL_FRONT_COLOR"), get("SET_IAL_BACK_COLOR"),
            get("SET_IAL_FRONT_BRIGHTNESS"), get("SET_IAL_BACK_BRIGHTNESS"), get("SET_INTERIOR_ATMOSPHERE_LAMP_AREA"))
    }

    fun read(): BydAmbientLightPolicy.Snapshot {
        val s = readRaw()
        check(BydAmbientLightPolicy.validSnapshot(s)) { "invalid-lamp-state" }
        return s
    }

    private fun set(color: Int, brightness: Int, area: Int): Int {
        require(BydAmbientLightPolicy.validApply(area, color, brightness))
        val ids = intArrayOf(id("SET_INTERIOR_ATMOSPHERE_LAMP_COLOR_SET"), id("SET_INTERIOR_ATMOSPHERE_LAMP_BRIGHTNESS_SET"),
            id("SET_INTERIOR_ATMOSPHERE_LAMP_AREA_SET"))
        return checkNotNull(car.setIntArray(BydAmbientLightPolicy.TYPE, ids, intArrayOf(color, brightness, area))) { "no-answer" }
    }

    private fun setArea(area: Int): Int {
        require(area in 1..3)
        return checkNotNull(car.setInt(BydAmbientLightPolicy.TYPE, id("SET_INTERIOR_ATMOSPHERE_LAMP_AREA_SET"), area)) { "no-answer" }
    }

    companion object {
        /**
         * Begin's restore snapshot and the hold baseline (#1332). The snapshot is checked as before; the baseline is
         * read unchecked like each apply's read, so a seeded retry still begins when the lamp now reads outside
         * DiPlay's range, and its first apply can write the lamp back.
         */
        fun beginWithBaseline(
            seed: BydAmbientLightPolicy.Snapshot?,
            read: () -> BydAmbientLightPolicy.Snapshot,
            readRaw: () -> BydAmbientLightPolicy.Snapshot,
        ): Pair<BydAmbientLightPolicy.Snapshot, BydAmbientLampHold.State> {
            val snapshot = seed ?: read()
            require(BydAmbientLightPolicy.validSnapshot(snapshot)) { "unsupported-state" }
            return snapshot to BydAmbientLampHold.State(readRaw())
        }

        /**
         * One apply. Reads the lamp first and calls [write] only when [BydAmbientLampHold] allows it; [write] sets
         * the lamp and returns its readback. [original] is the session's restore snapshot, which also settles a hold.
         */
        fun applyOrHold(
            hold: BydAmbientLampHold.State,
            nowMillis: Long,
            read: () -> BydAmbientLightPolicy.Snapshot,
            original: BydAmbientLightPolicy.Snapshot? = null,
            write: () -> BydAmbientLightPolicy.Snapshot,
        ): Pair<BydAmbientLampHold.State, Applied> {
            val current = read()
            val decision = BydAmbientLampHold.beforeApply(hold, current, nowMillis, original)
            if (!decision.write) return decision.state to Applied(current, held = true)
            val readback = write()
            return BydAmbientLampHold.written(readback) to Applied(readback, held = false)
        }
    }
}
