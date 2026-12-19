package com.carlink.core.ev

import kotlin.math.abs
import kotlin.math.pow

/**
 * How much energy this car really needs against [EnergyModel]'s road load: one factor on rolling and air
 * resistance together, learned from its own drives (tyres, roof box, trailer, an estimated drag area).
 * One factor, because ordinary driving cannot tell the two apart. Research and limits:
 * design/EV_ROUTING_ANDROID_AUTO.md, "Learned consumption".
 *
 * [average] fades with distance ([HALF_LIFE_KM]), so it keeps following the car. [recent] are the last
 * stretches' ratios: when [SHIFT_STRETCHES] in a row are far off the same way, the car changed (a trailer
 * on or off) and the factor moves at once.
 */
data class RoadFactor(
    /** Sum of ratio × km, and of km, both faded. */
    val sum: Double = 0.0,
    val km: Double = 0.0,
    val stretches: Int = 0,
    val recent: List<Double> = emptyList(),
) {
    /** The factor, starting at 1 with the model itself counting as [priorKm] of driving. */
    fun value(priorKm: Double): Float = ((priorKm + sum) / (priorKm + km)).coerceIn(MIN, MAX).toFloat()

    data class Update(val factor: RoadFactor, /** The car changed: worth telling Maps during the drive. */ val shifted: Boolean)

    fun add(s: Stretch, priorKm: Double): Update {
        val weight = if (s.climbM == null) UNKNOWN_CLIMB_WEIGHT else 1.0
        val keep = 0.5.pow(s.km / HALF_LIFE_KM)
        val now = value(priorKm)
        // Without the height, a long climb looks like a trailer: such stretches never count as a change.
        val last = if (s.climbM == null) emptyList() else (recent + s.ratio).takeLast(SHIFT_STRETCHES)
        val shifted = last.size == SHIFT_STRETCHES &&
            (last.all { it > now * (1 + SHIFT) } || last.all { it < now * (1 - SHIFT) })
        if (shifted) return Update(RoadFactor(last.average() * SHIFT_KM, SHIFT_KM, stretches + 1), true)
        return Update(RoadFactor(sum * keep + s.ratio * s.km * weight, km * keep + s.km * weight, stretches + 1, last), false)
    }

    fun encode(): String = (listOf(sum, km, stretches) + recent).joinToString(";")

    companion object {
        const val MIN = 0.75
        const val MAX = 1.5
        const val HALF_LIFE_KM = 300.0
        /** The model of a chosen car counts as this much driving; [EvCarModel.AUTOMATIC]'s guessed body as less. */
        const val PRIOR_KM = 60.0
        const val PRIOR_AUTOMATIC_KM = 20.0
        private const val UNKNOWN_CLIMB_WEIGHT = 0.3
        private const val SHIFT_STRETCHES = 3
        private const val SHIFT = 0.15
        private const val SHIFT_KM = 300.0

        fun priorKm(model: EvCarModel) = if (model == EvCarModel.AUTOMATIC) PRIOR_AUTOMATIC_KM else PRIOR_KM

        /** Anything unreadable starts over. */
        fun decode(text: String?): RoadFactor {
            val n = text?.split(';')?.map { it.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return RoadFactor() } ?: return RoadFactor()
            if (n.size < 3 || n[0] < 0 || n[1] < 0 || n[2] < 0) return RoadFactor()
            return RoadFactor(n[0], n[1], n[2].toInt(), n.drop(3).takeLast(SHIFT_STRETCHES))
        }
    }
}

/** One measured stretch: the [ratio] of the road load the car needed to the model's, and what it was measured on. */
data class Stretch(val ratio: Double, val km: Double, val kmh: Double, val usedWh: Double, val climbM: Double?, val outsideC: Float)

/**
 * Cuts a drive into stretches of [STRETCH_KM] or more and compares the energy used with the model's
 * (same tables as Maps gets). Needs an average of [MIN_KMH]: in town, braking and the heater hide the
 * road load. What the model cannot know is taken out first: the climb (GPS height) and the speed
 * gained. The car's speed may read a little high, so GPS speed corrects the distance.
 *
 * Not thread safe: one thread feeds it. Times are `elapsedRealtime` ms.
 */
class ConsumptionLearner(private val profile: EvProfile) {
    private class Open(val at: Long, val energyWh: Double, val mps: Double, val heightM: Double?) {
        var lastBattery = at
        var seconds = 0.0
        var wheelM = 0.0
        /** Where GPS speed was known: metres by GPS and by wheel. */
        var gpsM = 0.0
        var gpsWheelM = 0.0
        /** ∫v² dt and ∫v³ dt, with the temperature's factors folded into [linearNm] and [airV3]. */
        var rollingNm = 0.0
        var linearV2 = 0.0
        var airV3 = 0.0
        var lossJ = 0.0
    }

    private var open: Open? = null
    private var mps = 0.0
    private var movedAt = 0L
    private var gpsMps = 0.0
    private var gpsAt = 0L
    private val heights = ArrayDeque<Pair<Long, Double>>()
    private var outsideC = EnergyModel.DEFAULT_OUTSIDE_C

    /** The car's speed, about twice a second. */
    fun speed(at: Long, metersPerSecond: Double) {
        val dt = (at - movedAt) / 1000.0
        val o = open
        if (o != null && dt > 0) {
            if (dt > MAX_SPEED_GAP_S) open = null else {
                val v = (mps + metersPerSecond) / 2
                val road = EnergyModel.roadLoad(profile, outsideC)
                o.seconds += dt
                o.wheelM += v * dt
                o.rollingNm += road.roadLoadA * v * dt
                o.linearV2 += road.roadLoadB * v * v * dt
                o.airV3 += road.roadLoadC * v * v * v * dt
                o.lossJ += (EnergyModel.drivetrainLossW(v.toFloat(), 0) + EnergyModel.auxDrainW(outsideC)) * dt
                if (gpsAt > 0 && at - gpsAt <= MAX_GPS_AGE_MS) { o.gpsM += gpsMps * dt; o.gpsWheelM += v * dt }
            }
        }
        mps = metersPerSecond
        movedAt = at
    }

    fun gps(at: Long, metersPerSecond: Double?, heightM: Double?) {
        if (metersPerSecond != null) { gpsMps = metersPerSecond; gpsAt = at }
        if (heightM != null) {
            heights.addLast(at to heightM)
            while (heights.size > HEIGHTS) heights.removeFirst()
        }
    }

    /**
     * A battery reading: [energyWh] as Maps is told it, known to [stepWh]. Returns the stretch it ends, if
     * any. A null [energyWh] or charging starts over.
     */
    fun battery(at: Long, energyWh: Double?, stepWh: Double, charging: Boolean, outside: Float?): Stretch? {
        outside?.let { outsideC = it }
        if (energyWh == null || charging) { open = null; return null }
        val o = open
        if (o == null || at - o.lastBattery > MAX_BATTERY_GAP_MS) { begin(at, energyWh); return null }
        if (at <= o.lastBattery) return null // the same reading again
        // GPS found the height after the stretch began: start again, or its climb would look like consumption.
        if (o.heightM == null && height(at) != null) { begin(at, energyWh); return null }
        o.lastBattery = at
        val k = if (o.gpsWheelM > o.wheelM / 2) (o.gpsM / o.gpsWheelM).coerceIn(0.9, 1.1) else 1.0
        val meters = o.wheelM * k
        val used = o.energyWh - energyWh
        if (meters < STRETCH_KM * 1000 || used < stepWh * MIN_STEPS) {
            // Town traffic after a fast start, or a car that uses nothing: do not let it run on for ever.
            if (o.seconds > MAX_SECONDS) begin(at, energyWh)
            return null
        }
        val climb = height(at)?.let { end -> o.heightM?.let { end - it } }
        val result = measure(o, k, meters, used, climb)
        begin(at, energyWh)
        return result
    }

    private fun measure(o: Open, k: Double, meters: Double, used: Double, climb: Double?): Stretch? {
        val kmh = meters / o.seconds * 3.6
        if (kmh < MIN_KMH || (climb != null && abs(climb) > MAX_CLIMB_M)) return null
        val gained = profile.massKg * ((mps * mps - o.mps * o.mps) * k * k / 2 + GRAVITY * (climb ?: 0.0))
        val lifted = if (gained > 0) gained / UP_EFFICIENCY else gained * DOWN_EFFICIENCY
        val road = (o.rollingNm * k + o.linearV2 * k * k + o.airV3 * k * k * k) * (1 + EnergyModel.DRIVETRAIN_SHARE)
        val ratio = (used * 3600 - o.lossJ - lifted) / road
        if (ratio !in SANE) return null
        return Stretch(ratio, meters / 1000, kmh, used, climb, outsideC)
    }

    private fun begin(at: Long, energyWh: Double) { open = Open(at, energyWh, mps, height(at)) }

    /** The median of the last fixes: one GPS height is off by tens of metres. */
    private fun height(at: Long): Double? =
        heights.filter { at - it.first in -MAX_GPS_AGE_MS..HEIGHT_AGE_MS }.map { it.second }.sorted()
            .let { if (it.size < MIN_HEIGHTS) null else it[it.size / 2] }

    companion object {
        const val STRETCH_KM = 10.0
        const val MIN_KMH = 60.0
        /** The energy used must be at least this many steps of the reading (0.1 kWh, or 1 % of the pack). */
        const val MIN_STEPS = 10
        private const val MAX_SECONDS = 2 * 3600.0
        private const val MAX_SPEED_GAP_S = 10.0
        private const val MAX_BATTERY_GAP_MS = 150_000L
        private const val MAX_GPS_AGE_MS = 3_000L
        private const val HEIGHTS = 9
        private const val MIN_HEIGHTS = 3
        private const val HEIGHT_AGE_MS = 40_000L
        /** Above this the brakes and regeneration decide the energy, not the road load. */
        private const val MAX_CLIMB_M = 250.0
        private const val GRAVITY = 9.81
        private const val UP_EFFICIENCY = 0.92
        private const val DOWN_EFFICIENCY = 0.85
        /** A ratio outside this is a bad reading, not a car. */
        private val SANE = 0.5..2.2
    }
}
