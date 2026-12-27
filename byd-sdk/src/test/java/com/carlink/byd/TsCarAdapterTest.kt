package com.carlink.byd

import android.content.Context
import com.ts.lib.caradapter.CarAdapterManager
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TsCarAdapterTest {
    private val app: Context = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        CarAdapterManager.reset()
        TsCarAdapter.install(app)
    }

    @After fun tearDown() {
        TsCarAdapter.resetForTest()
        CarAdapterManager.reset()
    }

    @Test fun nothingIsReadUntilTheAdapterIsBound() {
        CarAdapterManager.speed = 42f
        assertTrue(TsCarAdapter.present)
        assertNull(TsCarAdapter.speedKmh())
        assertEquals("connected on first use", 1, CarAdapterManager.connects)
        CarAdapterManager.bound = true
        assertEquals(42.0, TsCarAdapter.speedKmh()!!, 0.001)
    }

    @Test fun aSpeedOutsideTheCarsRangeIsAFailedRead() {
        CarAdapterManager.bound = true
        CarAdapterManager.speed = 300f
        assertNull(TsCarAdapter.speedKmh())
        CarAdapterManager.speed = -1f
        assertNull(TsCarAdapter.speedKmh())
    }

    @Test fun parkNeutralAndDriveAreBydGearboxCodesAndReverseIsUnknown() {
        CarAdapterManager.bound = true
        for ((raw, code) in listOf(1 to 1, 3 to 3, 4 to 4, 2 to null, 0 to null, 7 to null)) {
            CarAdapterManager.shift = raw
            assertEquals("shift $raw", code, TsCarAdapter.gearCode())
        }
    }

    @Test fun theBatteryWaitsForTheCarsFirstReport() {
        CarAdapterManager.bound = true
        assertNull("0 % is the value before the car reports", TsCarAdapter.battery())
        CarAdapterManager.soc = 80f
        CarAdapterManager.kwh = -10f
        assertNull("-10 is the adapter's error value", TsCarAdapter.battery())
        CarAdapterManager.kwh = 60f
        val battery = TsCarAdapter.battery()!!
        assertEquals(80.0, battery.percent, 0.001)
        assertEquals(60.0, battery.remainingKwh, 0.001)
        assertEquals("no range getter: remaining energy over the car's average", 400, battery.rangeKm)
    }

    @Test fun theRangeIsTheCarsOwnWhenItGivesOne() {
        assertEquals(321, TsCarAdapter.range(321.4, 60.0, 15.0))
        assertEquals(400, TsCarAdapter.range(null, 60.0, 15.0))
        assertNull(TsCarAdapter.range(null, 60.0, null))
    }

    @Test fun answersOnceBound() {
        assertFalse(TsCarAdapter.answers(waitMillis = 0))
        CarAdapterManager.bound = true
        assertTrue(TsCarAdapter.answers(waitMillis = 0))
    }
}
