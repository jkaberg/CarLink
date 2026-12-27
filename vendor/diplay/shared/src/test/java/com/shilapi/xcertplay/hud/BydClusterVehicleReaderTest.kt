package com.shilapi.xcertplay.hud

import org.junit.Assert.*
import org.junit.Test

class BydClusterVehicleReaderTest {
    @Test fun decodesCanfdValuesWithoutRequiringRemainingEnergy() {
        val car = FakeBydCar(ints = mapOf(1246765118 to 15), floats = mapOf(1246777400 to 39f))
        val result = BydClusterVehicleReader.readBattery(car, BydBatteryProtocol.CANFD)
        assertEquals(39.0, result.first!!, 0.0)
        assertEquals(15, result.second)
        assertTrue(car.reads.none { it.first == 1005 })
    }

    @Test fun missingRangeDoesNotEraseValidCharge() {
        val car = FakeBydCar(ints = mapOf(1033203771 to -10011), floats = mapOf(1033543720 to 39f))
        val result = BydClusterVehicleReader.readBattery(car, BydBatteryProtocol.CAN)
        assertEquals(39.0, result.first!!, 0.0)
        assertNull(result.second)
    }

    @Test fun errorSentinelsAndNanAreNotVehicleReadings() {
        for (value in listOf(-1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val car = FakeBydCar(floats = mapOf(1246777400 to value))
            assertEquals(null to null, BydClusterVehicleReader.readBattery(car, BydBatteryProtocol.CANFD))
        }
    }

    @Test fun EachReadExpiresIndependentlyAndFutureTimestampsAreRejected() {
        val reading = ClusterVehicleReading("P",39.0,15,gearAt=10_000,batteryAt=1_000)
        assertEquals("P", reading.fresh(12_000).gear)
        assertEquals(39.0, reading.fresh(12_000).batteryPercent!!, 0.0)
        assertNull(reading.fresh(13_001).gear)
        assertNull(reading.fresh(16_001).batteryPercent)
        assertNull(reading.fresh(16_001).rangeKm)
        assertNull(reading.fresh(0).gear)
    }
}
