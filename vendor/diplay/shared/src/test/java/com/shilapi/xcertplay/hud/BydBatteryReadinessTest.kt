package com.shilapi.xcertplay.hud

import com.shilapi.xcertplay.transport.Iap2IdentificationConfig
import com.shilapi.xcertplay.transport.VehicleGear
import com.shilapi.xcertplay.transport.withVehicleStatusFrom
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
class BydBatteryReadinessTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val reading = BydBatteryReading(25.0, 150, 25.1, false, BydBatteryProtocol.CANFD)
    private val identification = Iap2IdentificationConfig(
        name = "test", modelIdentifier = "test", manufacturer = "test", serialNumber = "test",
        firmwareVersion = "1", hardwareVersion = "1", carPlayUsbInterfaceNumber = 3,
        vehicleStatusEnabled = true,
    )

    private fun status(car: FakeBydCar, protocol: String) =
        BydAdbAccess.readStatus(context, car) { BydBattery.read(car) { protocol } }

    @Test
    fun aCarThatStartsToAnswerPrimesTheNextConnectionFromTheSettingsCheck() {
        val unavailable = status(FakeBydCar(), "CANFD")
        assertNull(unavailable.batteryPercent)
        assertNull(unavailable.speedKmh)
        assertNull(unavailable.gear)
        assertFalse(identification.withVehicleStatusFrom(BydBatteryStatus).vehicleStatusEnabled)

        // A successful settings check must prime the provider, not just its label.
        val ready = status(FakeBydCar(
            ints = mapOf(1246765118 to 150, 876609560 to 15, 555745336 to 1),
            floats = mapOf(1246777400 to 25f, 882901008 to 25.1f, -1807745016 to 36f),
        ), "CANFD")
        assertEquals(25.0, ready.batteryPercent!!, 0.001)
        assertEquals(36.0, ready.speedKmh!!, 0.001)
        assertEquals(VehicleGear.PARK, ready.gear)
        assertTrue(identification.withVehicleStatusFrom(BydBatteryStatus).vehicleStatusEnabled)
        assertEquals(150, BydBatteryStatus.snapshot()!!.rangeKm)
        reconnectAfterIdleRefreshesWithoutWaitingForThePeriodicTick()
    }

    private fun reconnectAfterIdleRefreshesWithoutWaitingForThePeriodicTick() {
        BydBatteryStatus.readBattery = { reading }
        ShadowSystemClock.advanceBy(Duration.ofMinutes(4))
        BydBatteryStatus.start(context)
        awaitReading()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(4))
        assertNull(BydBatteryStatus.snapshot())
        assertFalse(identification.withVehicleStatusFrom(BydBatteryStatus).vehicleStatusEnabled)

        BydBatteryStatus.start(context)
        awaitReading()
        assertTrue(identification.withVehicleStatusFrom(BydBatteryStatus).vehicleStatusEnabled)
    }

    @Test
    fun staleReadingBecomesUsableAgainOnlyAfterFreshDataIsPublished() {
        var clock = 0L
        val cache = BydBatteryCache { clock }
        cache.accept(reading)
        clock += 181_000
        assertNull(cache.snapshot(20))
        cache.accept(BydBatteryReading(10.0, 60, 10.0, false, BydBatteryProtocol.CANFD))
        val fresh = cache.snapshot(20)!!
        assertEquals(10.0, fresh.batteryPercent, 0.001)
        assertEquals(100_400L, fresh.maxChargeWh)
    }

    @Test
    fun protocolChangesCannotReuseThePreviousCapacity() {
        val cache = BydBatteryCache { 0 }
        cache.accept(reading)
        assertEquals(100_400L, cache.snapshot(20)!!.maxChargeWh)
        cache.accept(BydBatteryReading(51.0, 36, null, true, BydBatteryProtocol.CAN))
        val can = cache.snapshot(20)!!
        assertEquals(51.0, can.batteryPercent, 0.001)
        assertNull(can.currentChargeWh)
        assertNull(can.maxChargeWh)
        cache.accept(BydBatteryReading(10.0, 60, 5.0, false, BydBatteryProtocol.CANFD))
        assertEquals(50_000L, cache.snapshot(20)!!.maxChargeWh)
    }

    @Test
    fun failedSampleClearsTheReadingAndCapacity() {
        val cache = BydBatteryCache { 0 }
        cache.accept(reading)
        cache.accept(null)
        assertNull(cache.snapshot(20))
        cache.accept(BydBatteryReading(10.0, 60, 5.0, false, BydBatteryProtocol.CANFD))
        assertEquals(50_000L, cache.snapshot(20)!!.maxChargeWh)
    }

    @Test
    fun settingsCheckPublishesCanWithoutEnergyAndClearsUnknownProtocol() {
        val car = FakeBydCar(
            ints = mapOf(1033203771 to 36, 876611608 to 1),
            floats = mapOf(1033543720 to 51f),
        )
        val ready = status(car, "CAN")
        assertEquals(BydAdbAccess.State.READY, ready.state)
        assertEquals(51.0, ready.batteryPercent!!, 0.001)
        assertEquals(36, ready.rangeKm)
        assertTrue(identification.withVehicleStatusFrom(BydBatteryStatus).vehicleStatusEnabled)
        assertNull(BydBatteryStatus.snapshot()!!.maxChargeWh)

        val unsupported = status(car, "UNKNOWN")
        assertEquals(BydAdbAccess.State.READY, unsupported.state)
        assertNull(unsupported.batteryPercent)
        assertNull(BydBatteryStatus.snapshot())
        assertFalse(identification.withVehicleStatusFrom(BydBatteryStatus).vehicleStatusEnabled)
    }

    private fun awaitReading() {
        val deadline = System.nanoTime() + 2_000_000_000L
        while (BydBatteryStatus.snapshot() == null && System.nanoTime() < deadline) Thread.sleep(5)
        assertNotNull("refresh should complete before the 30-second periodic tick", BydBatteryStatus.snapshot())
    }
}
