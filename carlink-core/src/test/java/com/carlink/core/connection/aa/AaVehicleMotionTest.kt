package com.carlink.core.connection.aa

import android.app.Application
import android.content.Intent
import android.os.SystemClock
import com.andrerinas.openheadunit.aap.protocol.proto.Sensors
import com.carlink.core.connection.aa.AaMotionFeed.Companion.put
import com.shilapi.xcertplay.transport.VehicleGear
import com.shilapi.xcertplay.transport.VehicleSpeedReading
import com.shilapi.xcertplay.transport.VehicleSpeedSample
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AaVehicleMotionTest {
    private val sent = mutableListOf<Pair<Int, ByteArray>>()
    private val sender: (Int, ByteArray) -> Boolean = { type, bytes -> sent += type to bytes; true }

    @After fun tearDown() {
        AaVehicleMotion.clear()
        AaVehicleEnergy.clear()
    }

    private fun start(on: Boolean) = Intent().putExtra(AaProtocol.EXTRA_MOTION, on)

    private fun reading(kmh: Double, gear: VehicleGear) = Intent().apply {
        put(AaMotionFeed.latest(VehicleSpeedReading(gear, listOf(VehicleSpeedSample(0, kmh / 3.6))))!!, SystemClock.elapsedRealtime())
    }

    private fun batch(type: Int) = Sensors.SensorBatch.parseFrom(sent.last { it.first == type }.second)

    @Test fun offAnnouncesNothing() {
        AaVehicleMotion.configure(start(false))
        assertNull(AaVehicleSensors.discovery())
        AaVehicleSensors.onSensorStarted(3, sender)
        AaVehicleMotion.onReading(reading(50.0, VehicleGear.DRIVE))
        assertTrue(sent.isEmpty())
    }

    @Test fun onAnnouncesSpeedGearAndBrakeWithoutAnEv() {
        AaVehicleMotion.configure(start(true))
        val discovery = AaVehicleSensors.discovery()!!
        assertArrayEquals(intArrayOf(3, 8, 7), discovery.sensorTypes)
        assertEquals(0, discovery.fuelTypes.size)
        assertEquals(0, discovery.connectorTypes.size)
    }

    @Test fun sendsTheCarsValuesInAndroidAutoUnits() {
        AaVehicleMotion.configure(start(true))
        AaVehicleSensors.discovery()
        intArrayOf(3, 8, 7).forEach { AaVehicleSensors.onSensorStarted(it, sender) }
        AaVehicleMotion.onReading(reading(72.0, VehicleGear.DRIVE))
        assertEquals(20_000, batch(3).getSpeedData(0).speedE6) // field 1 is m/s × 1000 (speed_e3)
        assertEquals(Sensors.SensorBatch.GearData.GEAR.DRIVE, batch(8).getGearData(0).gear)
        assertEquals(false, batch(7).getParkingbrakeData(0).isEngaged)

        AaVehicleMotion.onReading(reading(0.0, VehicleGear.PARK))
        assertEquals(0, batch(3).getSpeedData(0).speedE6)
        assertEquals(Sensors.SensorBatch.GearData.GEAR.PARK, batch(8).getGearData(0).gear)
        assertEquals(true, batch(7).getParkingbrakeData(0).isEngaged)
    }

    @Test fun onlyChangesAreSent() {
        AaVehicleMotion.configure(start(true))
        AaVehicleSensors.discovery()
        intArrayOf(3, 8, 7).forEach { AaVehicleSensors.onSensorStarted(it, sender) }
        AaVehicleMotion.onReading(reading(30.0, VehicleGear.DRIVE))
        sent.clear()
        AaVehicleMotion.onReading(reading(30.0, VehicleGear.DRIVE))
        assertTrue(sent.isEmpty())
        AaVehicleMotion.onReading(reading(31.0, VehicleGear.DRIVE))
        assertEquals(listOf(3), sent.map { it.first })
    }

    @Test fun aStaleReadingIsNotSent() {
        AaVehicleMotion.configure(start(true))
        AaVehicleMotion.onReading(Intent().apply {
            put(AaMotionFeed.Motion(10.0, VehicleGear.DRIVE), SystemClock.elapsedRealtime() - AaVehicleMotion.FRESH_MILLIS - 1)
        })
        AaVehicleSensors.discovery()
        AaVehicleSensors.onSensorStarted(3, sender)
        assertTrue(sent.isEmpty())
    }

    @Test fun theEvAndMotionShareOneDiscovery() {
        AaVehicleMotion.configure(start(true))
        AaVehicleEnergy.configure(Intent().apply {
            putExtra(AaProtocol.EXTRA_EV_CAPACITY_WH, 60_480L)
            putExtra(AaProtocol.EXTRA_EV_PLUGS, intArrayOf(5, 2))
        })
        assertArrayEquals(intArrayOf(23, 6, 3, 8, 7), AaVehicleSensors.discovery()!!.sensorTypes)
    }

    @Test fun speedNoiseUnderATenthOfAMetrePerSecondIsNoChange() {
        val a = AaMotionFeed.latest(VehicleSpeedReading(VehicleGear.DRIVE, listOf(VehicleSpeedSample(0, 10.01))))
        val b = AaMotionFeed.latest(VehicleSpeedReading(VehicleGear.DRIVE, listOf(VehicleSpeedSample(0, 10.04))))
        assertEquals(a, b)
    }
}
