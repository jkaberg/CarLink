package com.shilapi.xcertplay.hud

import com.shilapi.xcertplay.transport.VehicleGear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BydWheelSpeedTest {
    @Test
    fun readsSpeedInMetersPerSecond() {
        assertEquals(0.0, BydWheelSpeed.metersPerSecond(0.0)!!, 1e-9)
        assertEquals(10.0, BydWheelSpeed.metersPerSecond(36.0)!!, 1e-6)
    }

    @Test
    fun rejectsMissingOrImpossibleSpeed() {
        assertNull(BydWheelSpeed.metersPerSecond(null))
        assertNull(BydWheelSpeed.metersPerSecond(-1.0))
        assertNull(BydWheelSpeed.metersPerSecond(Double.NaN))
        assertNull(BydWheelSpeed.metersPerSecond(301.0))
    }

    @Test
    fun mapsGears() {
        assertEquals(VehicleGear.PARK, BydWheelSpeed.gear(1))
        assertEquals(VehicleGear.REVERSE, BydWheelSpeed.gear(2))
        assertEquals(VehicleGear.NEUTRAL, BydWheelSpeed.gear(3))
        assertEquals(VehicleGear.DRIVE, BydWheelSpeed.gear(4))
        assertEquals(VehicleGear.DRIVE, BydWheelSpeed.gear(5))
        assertEquals(VehicleGear.DRIVE, BydWheelSpeed.gear(6))
        assertNull(BydWheelSpeed.gear(0))
    }

    // #807: a DiLink 4.0 read nothing in default mode for a whole drive; the report has to say which read failed.
    @Test
    fun describesWhichReadGaveNothing() {
        val reads = WheelSpeedReads()
        reads.speed(-10011.0, null)
        reads.speed(null, null)
        reads.gear(0, null)
        assertEquals("car=READY speed=0/2 gear=none speedReply=-10011.0 gearReply=0", reads.describe("READY", null))
    }

    @Test
    fun aReadableGearAndSpeedNeedNoReplies() {
        val reads = WheelSpeedReads()
        reads.speed(36.0, 10.0)
        reads.gear(4, VehicleGear.DRIVE)
        assertEquals("car=READY speed=1/1 gear=D", reads.describe("READY", VehicleGear.DRIVE))
    }
}
