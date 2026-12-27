package com.shilapi.xcertplay.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BydClusterNaviModeTest {
    @Test
    fun readsTheModeFromTheCar() {
        fun read(value: Int) = BydClusterNaviMode.read(FakeBydCar(ints = mapOf(1086337074 to value)))
        assertEquals(BydClusterNaviMode.TURN_ON_BY_NAVI, read(2))
        assertEquals(BydClusterNaviMode.FULL, read(4))
        // An unknown value, or no answer.
        assertNull(read(9))
        assertNull(BydClusterNaviMode.read(FakeBydCar()))
    }

    @Test
    fun onlySmallAndFullShowTheMap() {
        assertEquals(
            listOf(BydClusterNaviMode.SMALL, BydClusterNaviMode.FULL),
            BydClusterNaviMode.entries.filter { it.showsMap },
        )
    }

    @Test
    fun readsTheVerifiedId() {
        val car = FakeBydCar()
        BydClusterNaviMode.read(car)
        assertEquals(listOf(1007 to 1086337074), car.reads)
    }
}
