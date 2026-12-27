package com.shilapi.xcertplay.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BydBatteryTest {
    // Replies from the car on 2026-09-28: 25 %, 150 km, 25.1 kWh left, not charging (BMS state 15).
    private val canFd = FakeBydCar(
        ints = mapOf(1246765118 to 150, 876609560 to 15),
        floats = mapOf(1246777400 to 25f, 882901008 to 25.1f),
    )

    private fun protocol(value: String?): (String) -> String? = { name -> value.takeIf { name == "ro.car.protocol" } }

    private fun read(car: FakeBydCar, value: String? = "CANFD") = BydBattery.read(car, protocol(value))

    private fun can(percent: Float = 51f, range: Int? = 36, remaining: Float? = null) = FakeBydCar(
        ints = listOfNotNull(range?.let { 1033203771 to it }, 876611608 to 1).toMap(),
        floats = listOfNotNull(1033543720 to percent, remaining?.let { 882901008 to it }).toMap(),
    )

    @Test
    fun readsTheCarsReplies() {
        val reading = read(canFd)!!

        assertEquals(25.0, reading.percent, 0.001)
        assertEquals(150, reading.rangeKm)
        assertEquals(25.1, reading.remainingKwh!!, 0.001)
        assertEquals(BydBatteryProtocol.CANFD, reading.protocol)
        assertFalse(reading.charging)
    }

    @Test
    fun aCarThatDoesNotAnswerGivesNoReading() {
        assertNull(read(FakeBydCar()))
    }

    @Test
    fun aMissingOrRejectedValueGivesNoReading() {
        assertNull(read(FakeBydCar(floats = canFd.floats)))
        assertNull(read(FakeBydCar(ints = canFd.ints, floats = canFd.floats + (1246777400 to -10011f))))
    }

    @Test
    fun theFirmwaresOwnIdsComeBeforeTheConstants() {
        val car = FakeBydCar(
            ints = mapOf(2 to 150),
            floats = mapOf(1 to 25f, 3 to 25.1f),
            names = mapOf(
                "Statistic.STATISTIC_ELEC_PERCENTAGE" to 1,
                "Statistic.STATISTIC_ELEC_DRIVING_RANGE" to 2,
                "Power.POWER_BATTERY_REMAIN_ELECTRICITY" to 3,
            ),
        )
        assertEquals(150, read(car)!!.rangeKm)
    }

    @Test
    fun theIphoneGetsWattHoursAndAWarningAtTheThreshold() {
        val reading = BydBatteryReading(percent = 25.0, rangeKm = 150, remainingKwh = 25.1, charging = false, protocol = BydBatteryProtocol.CANFD)

        val above = BydBattery.snapshot(reading, lowPercent = 20, fullKwh = null)
        assertFalse(above.rangeWarning)
        assertEquals(25_100L, above.currentChargeWh)
        assertEquals(100_400L, above.maxChargeWh)
        assertEquals(600, above.maxRangeKm)

        assertTrue(BydBattery.snapshot(reading, lowPercent = 25, fullKwh = null).rangeWarning)
    }

    @Test
    fun aLowChargeKeepsTheEarlierFullChargeEstimate() {
        val high = BydBatteryReading(percent = 80.0, rangeKm = 480, remainingKwh = 80.0, charging = false, protocol = BydBatteryProtocol.CANFD)
        val low = BydBatteryReading(percent = 5.0, rangeKm = 30, remainingKwh = 5.6, charging = false, protocol = BydBatteryProtocol.CANFD)

        assertNull(BydBattery.fullKwh(low))
        assertEquals(100_000L, BydBattery.snapshot(low, lowPercent = 20, fullKwh = BydBattery.fullKwh(high)).maxChargeWh)
    }

    @Test
    fun aCanCarWithoutRemainingEnergyStillReads() { // CarLink: the energy is asked for, and optional
        val car = can()
        val reading = read(car, "CAN\r\n")!!

        assertEquals(listOf(1014 to 1033543720, 1014 to 1033203771, 1005 to 882901008, 1009 to 876611608), car.reads)
        assertEquals(BydBatteryProtocol.CAN, reading.protocol)
        assertEquals(51.0, reading.percent, 0.001)
        assertEquals(36, reading.rangeKm)
        assertTrue(reading.charging)
        assertNull(reading.remainingKwh)
        assertNull(BydBattery.fullKwh(reading))
        val snapshot = BydBattery.snapshot(reading, 20, null)
        assertNull(snapshot.currentChargeWh)
        assertNull(snapshot.maxChargeWh)
        assertEquals(51.0, snapshot.batteryPercent, 0.001)
        assertEquals(36, snapshot.rangeKm)
    }

    // CarLink: replies from a DiLink 3 Tang EV on 2026-12-18 (78 %, 274 km, 62.3 kWh).
    @Test
    fun aCanCarsRemainingEnergyCountsOnlyForABatteryElectricPack() {
        fun remaining(kwh: Float) = read(can(78f, 274, kwh), "CAN")!!.remainingKwh

        assertEquals(62.3, remaining(62.3f)!!, 0.001)
        assertNull("a hybrid's 9 kWh", remaining(9f))
        assertNull("not a number of kWh", remaining(-1f))
    }

    @Test
    fun readsSysCarProtocolWhenRoIsEmpty() {
        // A 2024 Tang on DiLink 5 (dynasty di5, 2025 firmware) sets only sys.car.protocol.
        val reading = BydBattery.read(canFd) { name -> if (name == "ro.car.protocol") "" else "CANFD\n" }!!
        assertEquals(BydBatteryProtocol.CANFD, reading.protocol)
        assertEquals(150, reading.rangeKm)
    }

    @Test
    fun missingOrUnknownProtocolNeverFallsBackToCanfd() {
        for (value in listOf(null, "", "\r\n", "SOMEIP")) {
            val car = FakeBydCar(ints = canFd.ints, floats = canFd.floats)
            assertNull(read(car, value))
            assertTrue(car.reads.isEmpty())
        }
    }

    @Test
    fun invalidCanValuesGiveNoReading() {
        assertNull(read(can(range = null), "CAN"))
        for (invalid in listOf(Float.NaN, Float.POSITIVE_INFINITY, 101f, -1f)) {
            assertNull(read(can(percent = invalid), "CAN"))
        }
    }
}
