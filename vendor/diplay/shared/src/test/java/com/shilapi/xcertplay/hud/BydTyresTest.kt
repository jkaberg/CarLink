package com.shilapi.xcertplay.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BydTyresTest {
    @Test
    fun readsPressureAndTemperatureOfTheFourTyres() {
        val car = FakeBydCar(ints = mapOf(
            -1728052956 to 232, -1728052952 to 230, -1728052948 to 232, -1728052944 to 230,
            1246797848 to 11, 1246797860 to 10, 1246797872 to 11, 1246797884 to 10,
        ))
        assertEquals(BydTyreReading(listOf(232, 230, 232, 230), listOf(11, 10, 11, 10)), BydTyres.read(car))
        assertEquals(listOf(1016, 1016, 1016, 1016, 1007, 1007, 1007, 1007), car.reads.map { it.first })
    }

    @Test
    fun implausibleOrMissingValuesAreLeftOut() {
        val car = FakeBydCar(ints = mapOf(-1728052956 to 232, -1728052952 to 65535, 1246797848 to -40))
        assertEquals(
            BydTyreReading(listOf(232, null, null, null), listOf(-40, null, null, null)),
            BydTyres.read(car),
        )
    }

    @Test
    fun noPressureMeansNoReading() {
        assertNull(BydTyres.read(FakeBydCar()))
    }
}
