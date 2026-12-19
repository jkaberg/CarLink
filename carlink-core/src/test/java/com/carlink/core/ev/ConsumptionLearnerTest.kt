package com.carlink.core.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor
import kotlin.math.sin

class ConsumptionLearnerTest {
    private val tang = EvCarModel.TANG_86.profile!!

    /** A car that needs [factor] times the model's road load, read the way the BYD is: speed at 2 Hz, the battery every 30 s. */
    private class Car(val profile: EvProfile, var factor: Double, val stepWh: Double = 100.0, val outsideC: Float = 15f,
        val wheelReads: Double = 1.0, val gps: Boolean = true) {
        val learner = ConsumptionLearner(profile)
        var t = 1_000L
        var wh = 80_000.0
        var height = 100.0
        val stretches = mutableListOf<Stretch>()

        fun drive(km: Double, kmh: Double, climbPerKm: Double = 0.0, wave: Double = 5.0, charging: Boolean = false) {
            var m = 0.0
            var tick = 0
            val road = EnergyModel.roadLoad(profile, outsideC, factor.toFloat())
            while (m < km * 1000) {
                val v = (kmh + wave * sin(t / 40_000.0)) / 3.6
                val next = (kmh + wave * sin((t + 500) / 40_000.0)) / 3.6
                val lift = profile.massKg * 9.81 * climbPerKm / 1000 * v * 0.5 / 3600
                val kinetic = profile.massKg * (next * next - v * v) / 2 / 3600
                val wheelW = (road.roadLoadA + road.roadLoadB * v + road.roadLoadC * v * v) * v
                wh -= (wheelW + EnergyModel.drivetrainLossW(v.toFloat(), wheelW.toInt()) + EnergyModel.auxDrainW(outsideC)) * 0.5 / 3600 +
                    (if (lift > 0) lift / 0.92 else lift * 0.85) + kinetic
                m += v * 0.5
                height += climbPerKm / 1000 * v * 0.5
                t += 500
                learner.speed(t, next * wheelReads)
                if (gps && tick % 2 == 0) learner.gps(t, next, height + 12 * sin(tick.toDouble())) // a fix is metres off
                if (tick++ % 60 == 0) learner.battery(t, floor(wh / stepWh) * stepWh, stepWh, charging, outsideC)?.let { stretches += it }
            }
        }
        fun mean() = stretches.sumOf { it.ratio * it.km } / stretches.sumOf { it.km }
    }

    private fun learn(from: RoadFactor, stretches: List<Stretch>, prior: Double = RoadFactor.PRIOR_KM) =
        stretches.fold(from) { f, s -> f.add(s, prior).factor }

    @Test fun measuresTheCarsOwnRoadLoad() {
        for (factor in listOf(0.85, 1.0, 1.2)) {
            val car = Car(tang, factor).apply { drive(100.0, 105.0) }
            assertTrue("${car.stretches.size}", car.stretches.size >= 8)
            assertEquals(factor, car.mean(), 0.03)
        }
    }

    @Test fun theColdIsNotLearnedTwice() {
        val car = Car(tang, 1.0, outsideC = -10f).apply { drive(100.0, 90.0) }
        assertEquals(1.0, car.mean(), 0.03)
    }

    @Test fun hillsAreTakenOut() {
        val up = Car(tang, 1.0).apply { drive(60.0, 80.0, climbPerKm = 12.0) }
        assertEquals(1.0, up.mean(), 0.05)
        assertTrue(up.stretches.all { it.climbM!! > 90 })
        val down = Car(tang, 1.0).apply { drive(60.0, 80.0, climbPerKm = -8.0) }
        assertEquals(1.0, down.mean(), 0.05)
    }

    @Test fun aMountainPassTeachesNothing() {
        assertTrue(Car(tang, 1.0).apply { drive(40.0, 70.0, climbPerKm = 35.0) }.stretches.isEmpty())
    }

    @Test fun aSpeedometerThatReadsHighIsCorrectedByGps() {
        val car = Car(tang, 1.0, wheelReads = 1.04).apply { drive(100.0, 100.0) }
        assertEquals(1.0, car.mean(), 0.03)
    }

    @Test fun townTrafficAndChargingTeachNothing() {
        assertTrue(Car(tang, 1.3).apply { drive(40.0, 35.0) }.stretches.isEmpty())
        assertTrue(Car(tang, 1.3).apply { drive(40.0, 100.0, charging = true) }.stretches.isEmpty())
    }

    @Test fun aCarThatReportsOnlyPercentNeedsLongerStretches() {
        val car = Car(tang, 1.1, stepWh = 864.0).apply { drive(200.0, 105.0) }
        assertTrue(car.stretches.isNotEmpty() && car.stretches.all { it.km > 25 })
        assertEquals(1.1, car.mean(), 0.08)
    }

    @Test fun aLostSpeedReadingStartsOver() {
        val learner = ConsumptionLearner(tang)
        learner.speed(0, 28.0); learner.battery(0, 50_000.0, 100.0, false, null)
        learner.speed(500_000, 28.0) // 500 s without a speed: the distance is unknown
        assertNull(learner.battery(500_100, 46_000.0, 100.0, false, null))
    }

    private fun stretch(ratio: Double, climb: Double? = 0.0) = Stretch(ratio, 10.0, 100.0, 2_400.0, climb, 15f)

    @Test fun settlesOnTheCarAndOneOddDriveMovesItLittle() {
        val settled = learn(RoadFactor(), List(40) { stretch(1.10) })
        assertEquals(1.10f, settled.value(RoadFactor.PRIOR_KM), 0.025f)
        val odd = learn(settled, listOf(stretch(1.35)))
        assertEquals(settled.value(RoadFactor.PRIOR_KM), odd.value(RoadFactor.PRIOR_KM), 0.015f)
    }

    @Test fun followsWinterTyresWithinAFewHundredKm() {
        val summer = learn(RoadFactor(), List(60) { stretch(1.0) })
        val winter = learn(summer, List(40) { stretch(1.08) })
        assertTrue(winter.value(RoadFactor.PRIOR_KM) > 1.035f)
    }

    @Test fun aTrailerIsFollowedAfterThreeStretchesAndSoIsItsRemoval() {
        var f = learn(RoadFactor(), List(30) { stretch(1.0) })
        val on = List(3) { f.add(stretch(1.45), RoadFactor.PRIOR_KM).also { u -> f = u.factor } }
        assertEquals(listOf(false, false, true), on.map { it.shifted })
        assertTrue(f.value(RoadFactor.PRIOR_KM) > 1.3f)
        val off = List(3) { f.add(stretch(1.0), RoadFactor.PRIOR_KM).also { u -> f = u.factor } }
        assertTrue(off.last().shifted)
        assertTrue(f.value(RoadFactor.PRIOR_KM) < 1.05f)
    }

    @Test fun withoutTheHeightNothingCountsAsAChange() {
        var f = RoadFactor()
        repeat(6) { f.add(stretch(1.5, climb = null), RoadFactor.PRIOR_KM).also { u -> f = u.factor; assertFalse(u.shifted) } }
        assertTrue(f.value(RoadFactor.PRIOR_KM) < 1.2f)
    }

    @Test fun staysWithinLimitsAndSurvivesStorage() {
        val f = learn(RoadFactor(), List(200) { stretch(2.2) })
        assertEquals(RoadFactor.MAX.toFloat(), f.value(RoadFactor.PRIOR_KM), 0f)
        val g = RoadFactor(12.5, 11.0, 3, listOf(1.1, 1.2))
        assertEquals(g, RoadFactor.decode(g.encode()))
        for (bad in listOf(null, "", "x;1;2", "1;2", "NaN;1;1", "-1;5;2")) assertEquals(RoadFactor(), RoadFactor.decode(bad))
    }
}
