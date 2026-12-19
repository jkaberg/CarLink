package com.carlink.core.ev

import org.junit.Assert.assertEquals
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
        private var read = 0L to 0.0
        val stretches = mutableListOf<Stretch>()

        fun drive(km: Double, kmh: Double, climbPerKm: Double = 0.0, wave: Double = 5.0, charging: Boolean = false) {
            var m = 0.0
            var tick = 0
            val road = EnergyModel.roadLoad(profile, outsideC, factor.toFloat())
            while (m < km * 1000) {
                val v = (kmh + wave * sin(t / 40_000.0)) / 3.6
                val next = (kmh + wave * sin((t + 500) / 40_000.0)) / 3.6
                val lift = profile.massKg * 9.81 * climbPerKm / 1000 * v
                val kinetic = profile.massKg * (next * next - v * v) / 2 / 0.5
                val wheelW = (road.roadLoadA + road.roadLoadB * v + road.roadLoadC * v * v) * v + lift + kinetic
                // Driven: the model's losses. Braking: part of it comes back.
                val battery = if (wheelW > 0) wheelW + EnergyModel.drivetrainLossW(v.toFloat(), wheelW.toInt())
                    else wheelW * 0.8 + EnergyModel.drivetrainLossW(v.toFloat(), 0)
                wh -= (battery + EnergyModel.auxDrainW(outsideC)) * 0.5 / 3600
                m += v * 0.5
                height += climbPerKm / 1000 * v * 0.5
                t += 500
                learner.speed(t, next * wheelReads)
                if (gps && tick % 2 == 0) learner.gps(t, next, height + 12 * sin(tick.toDouble())) // a fix is metres off
                if (tick % 60 == 0) read = t to wh
                // The feed polls every 10 s: the reading is up to that old.
                if (tick++ % 60 == 18) learner.battery(read.first, floor(read.second / stepWh) * stepWh, stepWh, charging, outsideC)?.let { stretches += it }
            }
        }
        fun mean() = stretches.sumOf { it.ratio * it.km } / stretches.sumOf { it.km }
    }

    @Test fun measuresTheCarsOwnRoadLoad() {
        for (factor in listOf(0.85, 1.0, 1.2)) {
            val car = Car(tang, factor).apply { drive(100.0, 105.0) }
            assertTrue("${car.stretches.size}", car.stretches.size >= 15)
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
        assertTrue(up.stretches.all { it.climbM!! > 45 })
        val down = Car(tang, 1.0).apply { drive(60.0, 80.0, climbPerKm = -8.0) }
        assertEquals(1.0, down.mean(), 0.04)
        assertEquals(1.0, Car(tang, 1.0).apply { drive(60.0, 100.0, climbPerKm = -14.0) }.mean(), 0.05)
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

    @Test fun aSpeedReaderThatStopsTeachesNothing() {
        val learner = ConsumptionLearner(tang)
        for (t in 0L..180_000L step 500) learner.speed(t, 30.0)
        learner.battery(0, 50_000.0, 100.0, false, null)
        learner.battery(150_000, 49_000.0, 100.0, false, null)
        assertNull(learner.battery(250_000, 45_000.0, 100.0, false, null)) // no speed for 70 s
    }

    @Test fun aLostSpeedReadingStartsOver() {
        val learner = ConsumptionLearner(tang)
        learner.speed(0, 28.0); learner.battery(0, 50_000.0, 100.0, false, null)
        learner.speed(500_000, 28.0) // 500 s without a speed: the distance is unknown
        assertNull(learner.battery(500_100, 46_000.0, 100.0, false, null))
    }

    private fun stretch(ratio: Double, climb: Double? = 0.0) = Stretch(ratio, 5.0, 100.0, 1_200.0, climb, 15f)
    private fun long(from: RoadFactor, km: Int, ratio: Double) = (1..km / 5).fold(from) { f, _ -> f.add(stretch(ratio)) }
    private fun drive(from: DriveFactor, km: Int, ratio: Double, climb: Double? = 0.0) =
        (1..km / 5).fold(from) { f, _ -> f.add(stretch(ratio, climb)) }

    @Test fun theLongMemorySettlesAndOneOddDriveMovesItLittle() {
        val settled = long(RoadFactor(), 400, 1.10)
        assertEquals(1.10, settled.value(RoadFactor.PRIOR_KM), 0.025)
        assertEquals(settled.value(RoadFactor.PRIOR_KM), long(settled, 10, 1.35).value(RoadFactor.PRIOR_KM), 0.015)
    }

    @Test fun aSuddenLongTripAfterTownIsRightWithinTheTrip() {
        assertEquals(1.10, drive(DriveFactor(), 20, 1.10).value(), 0.055)
        assertEquals(1.10, drive(DriveFactor(), 100, 1.10).value(), 0.03)
    }

    @Test fun aTrailerIsFollowedWithin30KmAndSoIsItsRemovalOnTheSameDay() {
        val on = drive(drive(DriveFactor(), 150, 1.0), 25, 1.45)
        assertTrue("${on.value()}", on.value() > 1.35)
        assertTrue(drive(drive(on, 200, 1.45), 25, 1.0).value() < 1.05)
    }

    @Test fun aTailwindIsNotAThriftierCar() {
        val out = drive(DriveFactor(), 50, 0.69)
        assertTrue("${out.value()}", out.value() > 0.83)
        // And the way home, against the same wind, is not planned with the way out's figure for long.
        assertTrue("${drive(out, 25, 1.41).value()}", drive(out, 25, 1.41).value() > 1.3)
    }

    @Test fun withoutTheHeightNothingCountsAsAChange() {
        assertTrue(drive(DriveFactor(), 30, 1.5, climb = null).value() < 1.2)
    }

    @Test fun staysWithinLimitsAndSurvivesStorage() {
        assertEquals(RoadFactor.MAX, long(RoadFactor(), 1000, 2.2).value(RoadFactor.PRIOR_KM), 0.0)
        assertEquals(RoadFactor.MAX, drive(DriveFactor(), 300, 2.2).value(), 0.0)
        val g = RoadFactor(12.5, 11.0, 3); assertEquals(g, RoadFactor.decode(g.encode()))
        val d = DriveFactor(1.1, 5.5, 5.0, listOf(1.1 to 5.0)); assertEquals(d, DriveFactor.decode(d.encode()))
        for (bad in listOf(null, "", "x;1;2", "1;2", "NaN;1;1", "-1;5;2")) assertEquals(RoadFactor(), RoadFactor.decode(bad))
        for (bad in listOf(null, "", "x;1;1", "1", "1;2;3;4", "1;-1;5")) assertNull(DriveFactor.decode(bad))
    }
}
