package com.carlink.core.ev

import kotlin.math.abs
import kotlin.math.pow

/**
 * How much energy this car really needs against [EnergyModel]'s road load: one factor on rolling and air
 * resistance together (tyres, roof box, an estimated drag area). One factor, because ordinary driving cannot
 * tell the two apart. Research and limits: design/EV_ROUTING_ANDROID_AUTO.md, "Learned consumption".
 *
 * This is the long memory: a mean that fades with distance ([HALF_LIFE_KM]). [DriveFactor] follows the day.
 */
data class RoadFactor(
    /** Sum of ratio × km, and of km, both faded. */
    val sum: Double = 0.0,
    val km: Double = 0.0,
    val stretches: Int = 0,
) {
    /** The factor; [seed] (the model itself: 1) counts as [priorKm] of driving. */
    fun value(priorKm: Double, seed: Double = 1.0): Double = ((priorKm * seed + sum) / (priorKm + km)).coerceIn(MIN, MAX)

    fun add(s: Stretch): RoadFactor {
        val keep = 0.5.pow(s.km / HALF_LIFE_KM)
        return RoadFactor(sum * keep + s.ratio * s.km * s.weight, km * keep + s.km * s.weight, stretches + 1)
    }

    fun encode(): String = "$sum;$km;$stretches"

    companion object {
        const val MIN = 0.75
        const val MAX = 1.5
        const val HALF_LIFE_KM = 300.0
        /** Under this the cold memory is used: winter tyres and cold batteries are not next summer's car. */
        const val COLD_BELOW_C = 5
        /** The model of a chosen car counts as this much driving; [EvCarModel.AUTOMATIC]'s guessed body as less. */
        const val PRIOR_KM = 60.0
        const val PRIOR_AUTOMATIC_KM = 20.0

        fun priorKm(model: EvCarModel) = if (model == EvCarModel.AUTOMATIC) PRIOR_AUTOMATIC_KM else PRIOR_KM

        /** Anything unreadable starts over. */
        fun decode(text: String?): RoadFactor {
            val n = numbers(text)?.takeIf { it.size == 3 && it.all { v -> v >= 0 } } ?: return RoadFactor()
            return RoadFactor(n[0], n[1], n[2].toInt())
        }

        internal fun numbers(text: String?): List<Double>? =
            text?.split(';')?.map { it.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null }
    }
}

/**
 * This drive's own factor, so that a long trip after weeks in town is right within the trip: wind, load and
 * road today. [long], the long memory as the drive began, counts as [UP_KM] of it, or [DOWN_KM] when today is
 * thriftier: that is often a tailwind, and the way home is against it. When [SHIFT_STRETCHES] and [SHIFT_KM] in a
 * row are far above, the car changed (a trailer) and only they count; far below, it goes back to [long] at most.
 */
data class DriveFactor(val long: Double = 1.0, val sum: Double = 0.0, val km: Double = 0.0, val recent: List<Pair<Double, Double>> = emptyList()) {
    fun value(): Double {
        val prior = if (sum > long * km) UP_KM else DOWN_KM
        return ((prior * long + sum) / (prior + km)).coerceIn(RoadFactor.MIN, RoadFactor.MAX)
    }

    fun add(s: Stretch): DriveFactor {
        val now = value()
        // Without the height, a long climb looks like a trailer: such stretches never count as a change.
        val last = if (s.climbM == null) emptyList() else (recent + (s.ratio to s.km)).takeLast(RECENT)
        changed(last) { it > now * (1 + SHIFT) }?.let { return copy(sum = it * SHIFTED_COUNTS_KM, km = SHIFTED_COUNTS_KM, recent = emptyList()) }
        if (now > long * (1 + SHIFT)) changed(last) { it < now * (1 - SHIFT) }?.let { return copy(sum = 0.0, km = 0.0, recent = emptyList()) }
        val keep = 0.5.pow(s.km / HALF_LIFE_KM)
        return copy(sum = sum * keep + s.ratio * s.km * s.weight, km = km * keep + s.km * s.weight, recent = last)
    }

    /** The mean of the stretches at the end of [last] that are all [off], when they are enough. */
    private fun changed(last: List<Pair<Double, Double>>, off: (Double) -> Boolean): Double? {
        val run = last.takeLastWhile { off(it.first) }
        val km = run.sumOf { it.second }
        return if (run.size >= SHIFT_STRETCHES && km >= SHIFT_KM) run.sumOf { it.first * it.second } / km else null
    }

    fun encode(): String = (listOf(long, sum, km) + recent.flatMap { listOf(it.first, it.second) }).joinToString(";")

    companion object {
        private const val UP_KM = 20.0
        private const val DOWN_KM = 40.0
        private const val HALF_LIFE_KM = 80.0
        private const val SHIFT = 0.15
        private const val SHIFT_KM = 24.0
        private const val SHIFT_STRETCHES = 3
        private const val SHIFTED_COUNTS_KM = 100.0
        private const val RECENT = 8

        /** Null when unreadable. */
        fun decode(text: String?): DriveFactor? {
            val n = RoadFactor.numbers(text)?.takeIf { it.size >= 3 && it.size % 2 == 1 && it.all { v -> v >= 0 } } ?: return null
            return DriveFactor(n[0].coerceIn(RoadFactor.MIN, RoadFactor.MAX), n[1], n[2], n.drop(3).chunked(2) { it[0] to it[1] })
        }
    }
}

/** One measured stretch: the [ratio] of the road load the car needed to the model's, and what it was measured on. */
data class Stretch(val ratio: Double, val km: Double, val kmh: Double, val usedWh: Double, val climbM: Double?, val outsideC: Float) {
    /** A climb nobody measured may be in it. */
    val weight: Double get() = if (climbM == null) 0.3 else 1.0
}

/**
 * Cuts a drive into stretches of [STRETCH_KM] or more and compares the energy used with the model's
 * (same tables as Maps gets). Needs an average of [MIN_KMH]: in town, braking and the heater hide the
 * road load. What the model cannot know is taken out first: the climb (GPS height) and the speed
 * gained. The car's speed may read a little high, so GPS speed corrects the distance.
 *
 * A battery reading is up to 10 s old when it arrives, 300 m on a motorway: the sums are kept with their
 * times ([Sums]), and a stretch is cut where the car was when the battery was read.
 *
 * Not thread safe: one thread feeds it. Times are `elapsedRealtime` ms.
 */
class ConsumptionLearner(private val profile: EvProfile) {
    /** Running sums since the speed began: J, or N·m per power of the speed, with the temperature in them. */
    private data class Sums(val at: Long, val mps: Double, val seconds: Double = 0.0, val wheelM: Double = 0.0,
        /** Where GPS speed was known: metres by GPS and by wheel. */
        val gpsM: Double = 0.0, val gpsWheelM: Double = 0.0,
        val rolling: Double = 0.0, val linear: Double = 0.0, val air: Double = 0.0, val lossJ: Double = 0.0)

    private class Open(val sums: Sums, val energyWh: Double, val heightM: Double?) { var lastBattery = sums.at }

    private val track = ArrayDeque<Sums>()
    private var open: Open? = null
    private var gpsMps = 0.0
    private var gpsAt = 0L
    private val heights = ArrayDeque<Pair<Long, Double>>()
    private var outsideC = EnergyModel.DEFAULT_OUTSIDE_C
    private var road = EnergyModel.roadLoad(profile, outsideC)
    private var auxW = EnergyModel.auxDrainW(outsideC)

    /** The car's speed, about twice a second. */
    fun speed(at: Long, metersPerSecond: Double) {
        val last = track.lastOrNull()
        if (last == null || at - last.at > MAX_SPEED_GAP_MS) {
            // The distance in a gap is unknown.
            track.clear()
            open = null
            track.addLast(Sums(at, metersPerSecond))
            return
        }
        if (at <= last.at) return
        val dt = (at - last.at) / 1000.0
        val v = (last.mps + metersPerSecond) / 2
        val gps = gpsAt > 0 && at - gpsAt <= MAX_GPS_AGE_MS
        track.addLast(Sums(at, metersPerSecond, last.seconds + dt, last.wheelM + v * dt,
            last.gpsM + if (gps) gpsMps * dt else 0.0, last.gpsWheelM + if (gps) v * dt else 0.0,
            last.rolling + road.roadLoadA * v * dt, last.linear + road.roadLoadB * v * v * dt, last.air + road.roadLoadC * v * v * v * dt,
            last.lossJ + (EnergyModel.drivetrainLossW(v.toFloat(), 0) + auxW) * dt))
        while (at - track.first().at > KEEP_MS) track.removeFirst()
    }

    fun gps(at: Long, metersPerSecond: Double?, heightM: Double?) {
        if (metersPerSecond != null) { gpsMps = metersPerSecond; gpsAt = at }
        if (heightM != null) {
            heights.addLast(at to heightM)
            while (at - heights.first().first > KEEP_MS) heights.removeFirst()
        }
    }

    /**
     * A battery reading taken [at]: [energyWh] as Maps is told it, known to [stepWh]. Returns the stretch it
     * ends, if any. A null [energyWh] or charging starts over.
     */
    fun battery(at: Long, energyWh: Double?, stepWh: Double, charging: Boolean, outside: Float?): Stretch? {
        if (outside != null && outside != outsideC) {
            outsideC = outside
            road = EnergyModel.roadLoad(profile, outside)
            auxW = EnergyModel.auxDrainW(outside)
        }
        val now = track.lastOrNull { it.at <= at }?.takeIf { at - it.at <= MAX_SPEED_GAP_MS }
        if (energyWh == null || charging || now == null) { open = null; return null }
        val o = open
        if (o == null || at - o.lastBattery > MAX_BATTERY_GAP_MS) { open = Open(now, energyWh, height(at)); return null }
        if (at <= o.lastBattery) return null // the same reading again
        // GPS found the height after the stretch began: start again, or its climb would look like consumption.
        if (o.heightM == null && height(at) != null) { open = Open(now, energyWh, height(at)); return null }
        o.lastBattery = at
        val gpsWheelM = now.gpsWheelM - o.sums.gpsWheelM
        val wheelM = now.wheelM - o.sums.wheelM
        val k = if (gpsWheelM > wheelM / 2) ((now.gpsM - o.sums.gpsM) / gpsWheelM).coerceIn(0.9, 1.1) else 1.0
        val used = o.energyWh - energyWh
        if (wheelM * k < STRETCH_KM * 1000 || used < stepWh * MIN_STEPS) {
            // Town traffic after a fast start, or a car that uses nothing: do not let it run on for ever.
            if (now.seconds - o.sums.seconds > MAX_SECONDS) open = Open(now, energyWh, height(at))
            return null
        }
        val height = height(at)
        val result = measure(o.sums, now, k, used, if (height != null && o.heightM != null) height - o.heightM else null)
        open = Open(now, energyWh, height)
        return result
    }

    private fun measure(from: Sums, to: Sums, k: Double, used: Double, climb: Double?): Stretch? {
        val km = (to.wheelM - from.wheelM) * k / 1000
        val kmh = km / (to.seconds - from.seconds) * 3600
        if (kmh < MIN_KMH || (climb != null && abs(climb) > MAX_CLIMB_M_PER_KM * km)) return null
        val lifted = profile.massKg * ((to.mps * to.mps - from.mps * from.mps) * k * k / 2 + GRAVITY * (climb ?: 0.0))
        val model = (to.rolling - from.rolling) * k + (to.linear - from.linear) * k * k + (to.air - from.air) * k * k * k
        // A slope the wheels still drive down costs less at the wheels, with no regeneration: one share both ways.
        // Where they would mostly brake, the road load is not what was measured.
        if (model + lifted < model * MIN_DRIVEN) return null
        val ratio = ((used * 3600 - (to.lossJ - from.lossJ)) / (1 + EnergyModel.DRIVETRAIN_SHARE) - lifted) / model
        if (ratio !in SANE) return null
        return Stretch(ratio, km, kmh, used, climb, outsideC)
    }

    /** The median of the fixes around [at]: one GPS height is off by tens of metres. */
    private fun height(at: Long): Double? =
        heights.filter { abs(at - it.first) <= HEIGHT_WINDOW_MS }.map { it.second }.sorted()
            .let { if (it.size < MIN_HEIGHTS) null else it[it.size / 2] }

    companion object {
        const val STRETCH_KM = 5.0
        const val MIN_KMH = 60.0
        /** The energy used must be at least this many steps of the reading (0.1 kWh, or 1 % of the pack). */
        const val MIN_STEPS = 10
        private const val MAX_SECONDS = 2 * 3600.0
        private const val MAX_SPEED_GAP_MS = 10_000L
        private const val MAX_BATTERY_GAP_MS = 150_000L
        private const val MAX_GPS_AGE_MS = 3_000L
        /** How far back a battery reading may lie. */
        private const val KEEP_MS = 60_000L
        private const val HEIGHT_WINDOW_MS = 5_000L
        private const val MIN_HEIGHTS = 3
        /** Steeper on average, and the brakes decide the energy somewhere on the way. */
        private const val MAX_CLIMB_M_PER_KM = 20.0
        private const val MIN_DRIVEN = 0.4
        private const val GRAVITY = 9.81
        /** A ratio outside this is a bad reading, not a car. */
        private val SANE = 0.5..2.2
    }
}
