package com.shilapi.xcertplay.hud

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

class BydVehicleProbeTest {
    private val named = mapOf(
        "Speed.SPEED_AUTO_SPEED" to -1176502256,
        "Gearbox.GEARBOX_AUTO_MODE_TYPE" to 555745336,
        "Statistic.STATISTIC_ELEC_PERCENTAGE" to 1033543720,
        "Statistic.STATISTIC_ELEC_DRIVING_RANGE" to 1033543766,
        "Power.POWER_BATTERY_REMAIN_ELECTRICITY" to 1320165408,
        "Charging.CHARGING_BATTERY_DEVICE_STATE" to 1231032336,
    )

    @Test fun fieldsTheFirmwareNamesAreLiveValidated() {
        val car = FakeBydCar(
            ints = mapOf(555745336 to 1, 1033543766 to 150, 1231032336 to 1),
            floats = mapOf(-1176502256 to 36f, 1033543720 to 25f, 1320165408 to 25.1f),
            names = named,
        )

        val batch = BydVehicleCapabilityProbe.probeFields(car, 29, firmwareKey = "test")

        assertEquals(6, batch.repliedFields)
        assertTrue(batch.complete)
        assertTrue(batch.capabilities.motionSupported)
        assertTrue(batch.capabilities.batterySupported)
        assertTrue(batch.capabilities.chargingSupported)
        assertTrue(batch.capabilities.catalogAvailable)
        assertEquals(36.0, batch.capabilities.result(BydVehicleField.SPEED).value!!, 0.001)
        assertEquals(BydFieldSource.FIRMWARE, batch.capabilities.result(BydVehicleField.SOC).address!!.source)
        assertEquals(1014, batch.capabilities.result(BydVehicleField.SOC).address!!.device)
    }

    @Test fun aFirmwareWithoutNamesFallsBackToTheKnownIds() {
        val car = FakeBydCar(ints = mapOf(555745336 to 4), floats = mapOf(-1807745016 to 0f))

        val batch = BydVehicleCapabilityProbe.probeFields(car, 33, firmwareKey = "test")

        assertFalse(batch.complete) // the battery fields gave no answer at all: not saved as unsupported
        assertTrue(batch.capabilities.motionSupported)
        assertFalse(batch.capabilities.batterySupported)
        assertFalse(batch.capabilities.catalogAvailable)
        assertEquals(BydFieldSource.DEFAULT, batch.capabilities.result(BydVehicleField.SPEED).address!!.source)
    }

    @Test fun anImplausibleValueIsNotSupported() {
        val batch = BydVehicleCapabilityProbe.probeFields(
            FakeBydCar(ints = mapOf(555745336 to -10011)), 33, firmwareKey = "test",
        )

        assertEquals(1, batch.repliedFields)
        assertFalse(batch.capabilities.gearSupported)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
class BydVehicleFieldStoreTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        context.getSharedPreferences("diplay_byd_vehicle_fields", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("diplay_byd_outputs", Context.MODE_PRIVATE).edit().clear().commit()
        BydVehicleFieldStore.clearMemoryForTests()
    }

    @After fun tearDown() {
        setUp()
    }

    @Test fun legacyFeaturesStayInactiveUntilAProbeIsCached() {
        BydOutputSettings.setLegacyVehicleProbe(context, true)
        BydOutputSettings.setBatteryToIphone(context, true)
        BydOutputSettings.setWheelSpeedToIphone(context, true)
        BydOutputSettings.setVideoWhileParked(context, true)

        assertFalse(BydOutputSettings.batteryToIphoneActive(context))
        assertFalse(BydOutputSettings.wheelSpeedToIphoneActive(context))
        assertFalse(BydOutputSettings.videoWhileParkedActive(context))

        BydVehicleFieldStore.save(context, supportedCapabilities())
        // Model a killed/restarted app process: the persisted probe, not the singleton, must win.
        BydVehicleFieldStore.clearMemoryForTests()

        assertTrue(BydOutputSettings.batteryToIphoneActive(context))
        assertTrue(BydOutputSettings.wheelSpeedToIphoneActive(context))
        assertTrue(BydOutputSettings.videoWhileParkedActive(context))
        assertEquals(-1176502256, BydVehicleFieldStore.address(context, BydVehicleField.SPEED).fid)
        assertEquals(BydFieldSource.FIRMWARE, BydVehicleFieldStore.address(context, BydVehicleField.SPEED).source)
    }

    @Test fun socAndRangeRemainUsableWhenController13HasNoRemainingKwhField() {
        BydVehicleFieldStore.save(context, supportedCapabilities(without = setOf(BydVehicleField.REMAINING_KWH)))
        val car = FakeBydCar(ints = mapOf(1033543766 to 150, 1231032336 to 1), floats = mapOf(1033543720 to 25f))
        val reading = BydBattery.read(context, car)!!

        assertNull(reading.remainingKwh)
        assertTrue(reading.charging)
        BydOutputSettings.setBatteryToIphone(context, true)
        assertTrue(BydOutputSettings.batteryToIphoneActive(context))
    }

    @Test fun aConfirmedEnergyFieldMustRemainReadable() {
        BydVehicleFieldStore.save(context, supportedCapabilities())
        val car = FakeBydCar(ints = mapOf(1033543766 to 150, 1231032336 to 1), floats = mapOf(1033543720 to 25f))

        assertNull(BydBattery.read(context, car))
    }

    @Test fun freshInstallUsesTheDefaultDiLink5Addresses() {
        assertFalse(BydOutputSettings.legacyVehicleProbe(context))
        assertEquals(-1807745016, BydWheelSpeed.speedAddress(context, FakeBydCar()).fid)
        assertEquals(555745336, BydWheelSpeed.gearAddress(context, FakeBydCar()).fid)

        BydOutputSettings.setBatteryToIphone(context, true)
        BydOutputSettings.setWheelSpeedToIphone(context, true)
        BydOutputSettings.setVideoWhileParked(context, true)
        assertTrue(BydOutputSettings.batteryToIphoneActive(context))
        assertTrue(BydOutputSettings.wheelSpeedToIphoneActive(context))
        assertTrue(BydOutputSettings.videoWhileParkedActive(context))
    }

    @Test fun savedProbeMigratesToLegacyModeButCanSwitchBackWithoutDeletingIt() {
        BydVehicleFieldStore.save(context, supportedCapabilities())

        assertTrue(BydOutputSettings.legacyVehicleProbe(context))
        assertEquals(-1176502256, BydWheelSpeed.speedAddress(context, FakeBydCar()).fid)

        BydOutputSettings.setLegacyVehicleProbe(context, false)

        assertFalse(BydOutputSettings.legacyVehicleProbe(context))
        assertEquals(-1807745016, BydWheelSpeed.speedAddress(context, FakeBydCar()).fid)
        assertTrue(BydVehicleFieldStore.load(context)!!.motionSupported)
    }

    @Test fun aSavedProbeSurvivesFirmwareMetadataChanges() {
        BydVehicleFieldStore.save(context, supportedCapabilities())
        context.getSharedPreferences("diplay_byd_vehicle_fields", Context.MODE_PRIVATE)
            .edit().putString("firmware", "previous-controller-13-build").commit()
        BydVehicleFieldStore.clearMemoryForTests()

        val loaded = BydVehicleFieldStore.load(context)!!
        assertEquals("previous-controller-13-build", loaded.firmwareKey)
        assertTrue(loaded.motionSupported)
        assertTrue(loaded.batterySupported)
    }

    @Test fun hiddenCapabilitiesDoNotEraseTheirSavedSwitches() {
        BydOutputSettings.setWheelSpeedToIphone(context, true)
        BydVehicleFieldStore.save(
            context,
            supportedCapabilities(without = setOf(BydVehicleField.SPEED, BydVehicleField.GEAR)),
        )

        assertTrue(BydOutputSettings.wheelSpeedToIphone(context))
        assertFalse(BydOutputSettings.wheelSpeedToIphoneActive(context))

        BydVehicleFieldStore.save(context, supportedCapabilities())
        assertTrue(BydOutputSettings.wheelSpeedToIphone(context))
        assertTrue(BydOutputSettings.wheelSpeedToIphoneActive(context))
    }

    @Test fun automaticReplacementCannotDropPreviouslyConfirmedFields() {
        BydVehicleFieldStore.save(context, supportedCapabilities())
        val expected = BydVehicleFieldStore.load(context)
        val candidate = supportedCapabilities(without = setOf(BydVehicleField.GEAR))

        val result = BydVehicleFieldStore.replaceAutomatically(context, expected, candidate)

        assertEquals(setOf(BydVehicleField.GEAR), result.lostFields)
        assertFalse(result.saved)
        assertTrue(BydVehicleFieldStore.load(context)!!.gearSupported)
    }

    @Test fun anExplicitReplacementMayDropFieldsButNotOverwriteANewerSnapshot() {
        BydVehicleFieldStore.save(context, supportedCapabilities())
        val expected = BydVehicleFieldStore.load(context)!!
        val candidate = supportedCapabilities(without = setOf(BydVehicleField.GEAR))
        val newer = supportedCapabilities().copy(detectedAtMillis = expected.detectedAtMillis + 1)
        BydVehicleFieldStore.save(context, newer)

        assertFalse(BydVehicleFieldStore.replaceAnyway(context, expected, candidate))
        assertEquals(newer, BydVehicleFieldStore.load(context))

        assertTrue(BydVehicleFieldStore.replaceAnyway(context, newer, candidate))
        assertFalse(BydVehicleFieldStore.load(context)!!.gearSupported)
    }

    @Test fun lateAutomaticReplacementCannotOverwriteANewerSnapshot() {
        BydVehicleFieldStore.save(context, supportedCapabilities())
        val expected = BydVehicleFieldStore.load(context)!!
        val newer = supportedCapabilities().copy(detectedAtMillis = expected.detectedAtMillis + 1)
        BydVehicleFieldStore.save(context, newer)

        val result = BydVehicleFieldStore.replaceAutomatically(
            context,
            expected,
            supportedCapabilities().copy(detectedAtMillis = expected.detectedAtMillis + 2),
        )

        assertTrue(result.snapshotChanged)
        assertFalse(result.saved)
        assertEquals(newer.detectedAtMillis, BydVehicleFieldStore.load(context)!!.detectedAtMillis)
    }

    @Test fun aProbeTheCarDidNotAnswerCannotReplaceTheSavedSnapshot() {
        val saved = supportedCapabilities()
        BydVehicleFieldStore.save(context, saved)
        val batch = BydVehicleCapabilityProbe.probeFields(FakeBydCar(), 29)

        val outcome = BydVehicleCapabilityProbe.finishProbe(
            context,
            BydAdbAccess.State.READY,
            batch,
            persist = true,
        )

        assertNull(outcome.capabilities)
        assertEquals(saved.detectedAtMillis, BydVehicleFieldStore.load(context)!!.detectedAtMillis)
    }

    private fun supportedCapabilities(without: Set<BydVehicleField> = emptySet()): BydVehicleCapabilities {
        val fids = mapOf(
            BydVehicleField.SPEED to -1176502256,
            BydVehicleField.GEAR to 555745336,
            BydVehicleField.SOC to 1033543720,
            BydVehicleField.RANGE to 1033543766,
            BydVehicleField.REMAINING_KWH to 1320165408,
            BydVehicleField.BMS_STATE to 1231032336,
        )
        return BydVehicleCapabilities(
            fields = BydVehicleField.entries.associateWith { field ->
                if (field in without) BydFieldProbeResult(field, supported = false, address = null)
                else BydFieldProbeResult(
                        field,
                        supported = true,
                        address = BydReadAddress(field.defaultDevice, fids.getValue(field), field.transaction, BydFieldSource.FIRMWARE),
                    )
            },
            catalogAvailable = true,
            firmwareKey = BydVehicleFieldStore.firmwareKey(),
        )
    }
}
