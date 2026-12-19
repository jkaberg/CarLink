package com.carlink.core.connection.aa

import android.app.Application
import android.content.Intent
import android.os.Handler
import android.os.Looper
import org.robolectric.RuntimeEnvironment
import com.carlink.core.ev.EvCarModel
import com.carlink.core.ev.EvDebugReading
import com.carlink.core.ev.EvReading
import com.carlink.core.settings.UnifiedSettings
import com.carlink.core.settings.VehicleProfile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EvBatteryFeedTest {
    private val app = RuntimeEnvironment.getApplication()
    private var settings = UnifiedSettings(shareCarData = true, evModel = EvCarModel.ATTO3_60)
    private var profile = VehicleProfile.BYD_DILINK
    private var reading: EvReading? = EvReading(64.0, 38_400, 310, false, 0)
    private var reads = 0
    private val feed = EvBatteryFeed(app, { settings }, { profile }, read = { reads++; reading }, lowPercent = { 15 },
        handler = Handler(Looper.getMainLooper()))

    @After fun tearDown() { feed.stop(); driving.stop(); EvDebugReading.reading = null }

    private fun extras() = Intent().apply(feed.startExtras())

    @Test fun offOrNotBydAnnouncesNothing() {
        settings = settings.copy(shareCarData = false)
        assertNull(feed.capability())
        assertFalse(extras().hasExtra(AaProtocol.EXTRA_EV_CAPACITY_WH))
        settings = settings.copy(shareCarData = true)
        profile = VehicleProfile.GENERIC
        assertNull(feed.capability())
    }

    @Test fun theSwitchLeftOnOnAnotherCarNeverReadsIt() {
        profile = VehicleProfile.GENERIC // e.g. another car brand chosen later, or a BYD unit's backup restored
        val sent = mutableListOf<Intent>()
        assertFalse(extras().hasExtra(AaProtocol.EXTRA_EV_CAPACITY_WH))
        feed.start { extras -> sent += Intent().apply(extras) }
        shadowOf(Looper.getMainLooper()).idleFor(EvBatteryFeed.POLL_MILLIS * 3, TimeUnit.MILLISECONDS)
        assertEquals(0, reads)
        assertTrue(sent.isEmpty())
    }

    @Test fun aChosenModelAnnouncesWithoutAReading() {
        reading = null
        val intent = extras()
        assertEquals(60_480L, intent.getLongExtra(AaProtocol.EXTRA_EV_CAPACITY_WH, 0))
        assertEquals(EvCarModel.ATTO3_60.name, intent.getStringExtra(AaProtocol.EXTRA_EV_MODEL))
        assertEquals(15, intent.getIntExtra(AaProtocol.EXTRA_EV_LOW_PERCENT, 0))
        assertFalse(intent.hasExtra(AaProtocol.EXTRA_BATTERY_PERCENT))
    }

    @Test fun automaticLearnsThePackFirst() {
        settings = settings.copy(evModel = EvCarModel.AUTOMATIC)
        reading = EvReading(30.0, 18_000, 100, false, 0)
        assertFalse(extras().hasExtra(AaProtocol.EXTRA_EV_CAPACITY_WH)) // too low to learn from
        reading = EvReading(80.0, 48_000, 400, false, 0)
        extras() // learns 60 kWh, but this start was decided without it
        val next = extras()
        assertEquals(60_000L, next.getLongExtra(AaProtocol.EXTRA_EV_CAPACITY_WH, 0))
        assertEquals(80.0, next.getDoubleExtra(AaProtocol.EXTRA_BATTERY_PERCENT, 0.0), 0.0)
        assertEquals(60_000L, EvBatteryFeed.learnedCapacityWh(app))
    }

    @Test fun pollsUntilStopped() {
        val sent = mutableListOf<Intent>()
        feed.start { extras -> sent += Intent().apply(extras) }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, sent.size)
        shadowOf(Looper.getMainLooper()).idleFor(EvBatteryFeed.POLL_MILLIS, TimeUnit.MILLISECONDS)
        assertEquals(2, sent.size)
        feed.stop()
        shadowOf(Looper.getMainLooper()).idleFor(EvBatteryFeed.POLL_MILLIS * 3, TimeUnit.MILLISECONDS)
        assertEquals(2, sent.size)
        assertEquals(64.0, sent[0].getDoubleExtra(AaProtocol.EXTRA_BATTERY_PERCENT, 0.0), 0.0)
    }

    @Test fun theDebugReadingSkipsTheBydCheck() {
        settings = UnifiedSettings(evModel = EvCarModel.SEAL_82)
        profile = VehicleProfile.GENERIC
        EvDebugReading.reading = EvReading(55.0, null, 250, false, 0)
        val intent = extras()
        assertEquals(82_500L, intent.getLongExtra(AaProtocol.EXTRA_EV_CAPACITY_WH, 0))
        assertTrue(intent.hasExtra(AaProtocol.EXTRA_BATTERY_PERCENT))
    }

    private var wall = 1_000_000_000L
    private var at = 1_000L

    /** 100 km/h on the flat, the car using [factor] times the model's road load; 30 s a reading, 0.1 kWh steps. */
    private fun drive(feed: EvBatteryFeed, readings: Int, factor: Float, outsideC: Int) {
        val v = 100 / 3.6
        val p = com.carlink.core.ev.EnergyModel.roadLoad(EvCarModel.ATTO3_60.profile!!, outsideC.toFloat(), factor)
        val wheelW = ((p.roadLoadA + p.roadLoadB * v + p.roadLoadC * v * v) * v).toInt()
        val watts = wheelW + com.carlink.core.ev.EnergyModel.drivetrainLossW(v.toFloat(), wheelW) + com.carlink.core.ev.EnergyModel.auxDrainW(outsideC.toFloat())
        var wh = 38_400.0
        repeat(readings) {
            reading = EvReading(wh / 600, (wh / 100).toLong() * 100, 310, false, at, outsideC)
            shadowOf(Looper.getMainLooper()).idleFor(EvBatteryFeed.POLL_MILLIS, TimeUnit.MILLISECONDS)
            repeat(60) { at += 500; feed.onSpeed(at, v); if (it % 2 == 0) gpsTo?.invoke(at, v, 50.0) }
            wh -= watts * 30 / 3600
        }
    }
    private var gpsTo: ((Long, Double?, Double?) -> Unit)? = null
    private val driving = EvBatteryFeed(app, { settings }, { profile }, read = { reading }, lowPercent = { 15 },
        handler = Handler(Looper.getMainLooper()), wallClock = { wall }, gps = { to -> gpsTo = to; { gpsTo = null } })
    private fun factor() = Intent().apply(driving.startExtras()).getFloatExtra(AaProtocol.EXTRA_EV_ROAD_FACTOR, 0f)

    @Test fun aLongTripIsCorrectedWhileDrivingAndRemembered() {
        val sent = mutableListOf<Intent>()
        assertEquals(1f, factor(), 0f)
        driving.start { extras -> sent += Intent().apply(extras) }
        drive(driving, 60, 1.25f, 15) // 50 km
        val told = sent.map { it.getFloatExtra(AaProtocol.EXTRA_EV_ROAD_FACTOR, 0f) }
        assertEquals(1f, told.first(), 0f)
        assertTrue("$told", told.last() in 1.14f..1.3f) // 1.18 by now; the last 3 % wait until they settle
        assertTrue("told ${told.distinct()}", told.distinct().size <= 8)
        driving.stop()
        assertNull(gpsTo)
        assertEquals(told.last(), factor(), 0.04f) // a coffee stop keeps the day
        wall += 24 * 3_600_000L
        val nextDay = factor()
        assertTrue("$nextDay", nextDay in 1.04f..1.15f) // the long memory only
        settings = settings.copy(evModel = EvCarModel.TANG_86)
        assertEquals(1f, factor(), 0f) // another car starts from its own model
        settings = settings.copy(evModel = EvCarModel.ATTO3_60)
        com.carlink.core.learn.Learned.resetAll(app)
        assertEquals(1f, factor(), 0f)
        assertTrue(EvBatteryFeed.learnedCapacityWh(app)!! > 0) // Automatic needs it to announce the car
    }

    @Test fun winterIsRememberedApartFromSummer() {
        driving.startExtras()
        driving.start { }
        drive(driving, 60, 1.25f, -5)
        driving.stop()
        wall += 24 * 3_600_000L
        assertTrue(factor() > 1.04f)
        reading = reading!!.copy(outsideC = 18)
        assertEquals(1f, factor(), 0f)
        assertEquals(1, EvBatteryFeed.consumptionReasons(app).size)
    }
}
