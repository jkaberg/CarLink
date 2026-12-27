package com.carlink.core.ev

import com.carlink.byd.BydCarApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class BydCarDataTest {
    /** Answers getInt from [read]; this firmware has none of the SDK names. */
    private class Car(private val read: (device: Int, fid: Int) -> Int?) : BydCarApi {
        override fun getInt(device: Int, fid: Int) = read(device, fid)
        override fun getFloat(device: Int, fid: Int): Float? = null
        override fun getBuffer(device: Int, fid: Int): ByteArray? = null
        override fun setInt(device: Int, fid: Int, value: Int): Int? = null
        override fun setIntArray(device: Int, fids: IntArray, values: IntArray): Int? = null
        override fun setBuffer(device: Int, fid: Int, value: ByteArray): Int? = null
        override fun fid(symbol: String): Int? = null
        override fun deviceType(name: String): Int? = null
    }

    @After fun tearDown() = BydCarData.reset()

    private val can = BydCarData.Ids.order(BydCarData.Ids.CAN)
    private val canFd = BydCarData.Ids.order(BydCarData.Ids.CANFD)

    @Test fun theProtocolPicksTheSdkAddressesFirst() {
        assertEquals(BydCarData.Ids.CAN, BydCarData.Ids.of { if (it == "ro.car.protocol") "CAN\n" else null })
        assertEquals(BydCarData.Ids.CANFD, BydCarData.Ids.of { if (it == "ro.car.protocol") "" else "CANFD" }) // DiLink 5 Tang
        assertNull(BydCarData.Ids.of { "" })
        assertEquals(listOf(BydCarData.Ids.CAN, BydCarData.Ids.CANFD), can)
        assertEquals(listOf(BydCarData.Ids.CANFD, BydCarData.Ids.CAN), BydCarData.Ids.order(null))
    }

    @Test fun theSdksOwnNamesComeFirstAndAMissingNameKeepsTheProtocolsValue() {
        val named = BydCarData.Ids.named({ if (it == "Statistic.STATISTIC_BATTERY_HEALTHY_INDEX") 1145047080 else null }, BydCarData.Ids.CAN)!!
        assertEquals(BydCarData.Ids("SDK", 0x13B00038, 0x408, 1145047080, 0x44500810), named)
        assertEquals(listOf(named, BydCarData.Ids.CAN, BydCarData.Ids.CANFD), BydCarData.Ids.order(BydCarData.Ids.CAN, named))
        assertNull(BydCarData.Ids.named({ null }, BydCarData.Ids.CAN)) // no SDK (unit tests, other cars)
    }

    @Test fun aDiLink3TangReadsTheOutsideTemperatureFromTheAcSensor() {
        // Read on the car: everything answers -10011 except the CAN A/C sensor, 1 (the dash showed 1 °C).
        val car = Car { device, fid -> if (device == 1000 && fid == 0x13B00038) 1 else -10011 }
        assertEquals(1, BydCarData.outsideC(car, can))
        assertEquals(1, BydCarData.outsideC(car, canFd)) // a wrong or unknown protocol falls back
    }

    @Test fun outsideTemperatureFallsBackToTheAcSensorWhenTheInstrumentReadsZero() {
        fun car(instrument: Int, ac: Int) = Car { _, fid -> if (fid == 0x4A503040) instrument else ac }
        assertEquals(-5, BydCarData.outsideC(car(-5, 9), canFd))
        assertEquals(9, BydCarData.outsideC(car(0, 9), canFd))
        assertEquals(0, BydCarData.outsideC(car(0, 200), canFd))
        assertNull(BydCarData.outsideC(Car { _, _ -> null }, canFd))
    }

    @Test fun stateOfHealthTriesTheProtocolsAddressFirstAndDropsNonsense() {
        val car = Car { _, fid -> when (fid) { 0x44400028 -> 97; 0x44400828 -> 88; else -> null } }
        assertEquals(97, BydCarData.sohPercent(car, canFd))
        assertEquals(88, BydCarData.sohPercent(car, can))
        assertEquals(88, BydCarData.sohPercent(Car { _, fid -> if (fid == 0x44400828) 88 else -10011 }, canFd))
        assertNull(BydCarData.sohPercent(Car { _, _ -> 20 }, can))
    }

    @Test fun eachReadingKeepsItsTimeAndTheSohIsReadAtMostThreeTimes() {
        var sohCalls = 0
        val car = Car { device, fid ->
            when {
                fid == 1148190776 -> 20 // the battery's temperature, logged with the SOH
                device == 1014 -> { sohCalls++; 20 }
                else -> 4
            }
        }
        repeat(5) { BydCarData.onBatteryRead(at = 1_000L + it, car = car) }
        assertEquals(BydCarData.Values(4, null, 1_004L), BydCarData.latest)
        assertEquals(6, sohCalls) // both protocols (no SDK or property here), three tries
    }

    @Test fun anUnknownProtocolStillReads() {
        BydCarData.onBatteryRead(at = 1L, car = Car { _, _ -> 4 })
        assertEquals(4, BydCarData.latest?.outsideC)
    }
}
