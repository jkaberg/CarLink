package com.carlink.core.connection.aa

import android.app.Application
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import com.andrerinas.openheadunit.HostIntegration
import com.andrerinas.openheadunit.aap.protocol.proto.Sensors
import com.carlink.core.connection.aa.AaMotionFeed.Companion.put
import com.carlink.core.core.Engine
import com.carlink.core.settings.UnifiedSettings
import com.shilapi.xcertplay.transport.VehicleGear
import com.shilapi.xcertplay.transport.VehicleSpeedReading
import com.shilapi.xcertplay.transport.VehicleSpeedSample
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AaVehicleMotionTest {
    private val app: Application = RuntimeEnvironment.getApplication()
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

    private fun startVideo(settings: UnifiedSettings) = Intent().apply(AaMotionFeed(app, { settings }).startExtras())

    private fun startSensors() {
        AaVehicleSensors.discovery()
        intArrayOf(13, 3, 8, 7).forEach { AaVehicleSensors.onSensorStarted(it, sender) }
    }

    private fun status() = batch(13).getDrivingStatus(0).status

    @Test fun withoutVideoTheDrivingStatusStaysTheEngines() {
        AaVehicleMotion.configure(startVideo(UnifiedSettings(shareCarData = true)))
        startSensors()
        AaVehicleMotion.onReading(reading(50.0, VehicleGear.DRIVE))
        assertEquals(0, AaVehicleSensors.drivingStatus())
        assertTrue(sent.none { it.first == 13 })
        assertFalse(HostIntegration.videoApps)
        assertFalse(HostIntegration.presentsParked)
    }

    @Test fun videoWhileParkedFollowsTheGearEvenWithoutSharedCarData() {
        AaVehicleMotion.configure(startVideo(UnifiedSettings(shareCarData = false, videoWhileParked = true)))
        assertTrue(HostIntegration.videoApps)
        assertFalse(HostIntegration.presentsParked)
        startSensors()
        assertEquals("an unread gear counts as driving", 1, status())
        AaVehicleMotion.onReading(reading(0.0, VehicleGear.PARK))
        assertEquals(0, status())
        sent.clear()
        AaVehicleMotion.onReading(reading(5.0, VehicleGear.DRIVE))
        assertEquals("the ban goes out before the car's motion", 13, sent.first().first)
        assertEquals(1, status())
    }

    @Test fun videoStopsWhenTheCarIsNoLongerRead() {
        AaVehicleMotion.configure(startVideo(UnifiedSettings(videoWhileParked = true)))
        startSensors()
        AaVehicleMotion.onReading(reading(0.0, VehicleGear.PARK))
        assertEquals(0, status())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(AaVehicleMotion.FRESH_MILLIS + 10))
        assertEquals(1, status())
    }

    @Test fun videoWhileDrivingAlwaysTellsThePhoneTheCarIsParked() {
        AaVehicleMotion.configure(startVideo(UnifiedSettings(shareCarData = true, videoWhileParked = true, videoWhileDriving = true)))
        assertTrue(HostIntegration.presentsParked)
        startSensors()
        fun assertParked() {
            assertEquals(0, status())
            assertEquals(0, batch(3).getSpeedData(0).speedE6)
            assertEquals(Sensors.SensorBatch.GearData.GEAR.PARK, batch(8).getGearData(0).gear)
            assertEquals(true, batch(7).getParkingbrakeData(0).isEngaged)
        }
        assertParked()
        AaVehicleMotion.onReading(reading(90.0, VehicleGear.DRIVE))
        assertParked()
        AaVehicleMotion.clear()
        assertFalse(HostIntegration.videoApps)
        assertFalse(HostIntegration.presentsParked)
    }

    @Test fun drivingVideoNeedsTheVideoSwitchItself() {
        AaVehicleMotion.configure(startVideo(UnifiedSettings(shareCarData = false, videoWhileDriving = true)))
        assertFalse(HostIntegration.presentsParked)
        assertNull(AaVehicleSensors.discovery())
    }

    @Test fun aChangedVideoSwitchReconnectsAndroidAutoOnly() {
        val off = UnifiedSettings()
        val parked = off.copy(videoWhileParked = true)
        val driving = parked.copy(videoWhileDriving = true)
        for ((before, next) in listOf(off to parked, parked to driving, driving to parked)) {
            assertTrue(next.needsReconnect(before, Engine.ANDROID_AUTO))
            assertFalse(next.needsReconnect(before, Engine.CARPLAY))
        }
    }
}
