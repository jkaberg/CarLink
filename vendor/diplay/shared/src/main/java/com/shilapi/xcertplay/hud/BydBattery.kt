package com.shilapi.xcertplay.hud

import android.content.Context
import android.util.Log
import android.os.SystemClock
import com.carlink.byd.BydCar // CarLink
import com.carlink.byd.BydCarApi // CarLink
import com.shilapi.xcertplay.transport.VehicleStatusProvider
import com.shilapi.xcertplay.transport.VehicleStatusSnapshot
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal enum class BydBatteryProtocol(val percentId: Int, val rangeId: Int, val chargingStateId: Int) {
    CAN(1033543720, 1033203771, 876611608),
    CANFD(1246777400, 1246765118, 876609560),
}

/** The traction battery as BYD's statistic, power and charging devices report it. */
internal data class BydBatteryReading(
    val percent: Double,
    val rangeKm: Int,
    val remainingKwh: Double?,
    val charging: Boolean,
    val protocol: BydBatteryProtocol? = null,
)

/**
 * CarLink: reads the traction battery through the BYD SDK in this process. The head unit's ro.car.protocol
 * (or sys.car.protocol) selects the fallback addresses when the firmware does not name a field.
 */
internal object BydBattery {
    private const val STATISTIC_DEVICE = 1014
    private const val POWER_DEVICE = 1005
    private const val CHARGING_DEVICE = 1009
    private const val BMS_CHARGING = 1
    private const val MIN_CAN_PACK_KWH = 25.0 // CarLink

    // The Tang with DiLink 5 sets only sys.car.protocol; keep that fallback.
    fun protocol(property: (String) -> String? = ::systemProperty): BydBatteryProtocol? {
        val value = property("ro.car.protocol")?.trim()?.takeIf { it.isNotEmpty() }
            ?: property("sys.car.protocol")?.trim()
        return when (value) {
            "CAN" -> BydBatteryProtocol.CAN
            "CANFD" -> BydBatteryProtocol.CANFD
            else -> null
        }
    }

    /** CarLink: this process's system property, without a shell. */
    private fun systemProperty(name: String): String? = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, name) as? String
    }.getOrNull()

    fun percent(car: BydCarApi, protocol: BydBatteryProtocol): Double? =
        car.getFloat(STATISTIC_DEVICE, BydVehicleField.SOC.sdkFid(car) ?: protocol.percentId)?.toDouble()

    fun range(car: BydCarApi, protocol: BydBatteryProtocol): Int? =
        car.getInt(STATISTIC_DEVICE, BydVehicleField.RANGE.sdkFid(car) ?: protocol.rangeId)

    private fun remaining(car: BydCarApi): Double? = car.getFloat(
        POWER_DEVICE, BydVehicleField.REMAINING_KWH.sdkFid(car) ?: BydVehicleField.REMAINING_KWH.defaultFid,
    )?.toDouble()

    /** Unknown protocols give no reading. CarLink: CAN reads the remaining energy when the car has it ([canRemaining]). */
    fun read(car: BydCarApi, property: (String) -> String? = ::systemProperty): BydBatteryReading? {
        val protocol = protocol(property) ?: return null
        val percent = percent(car, protocol)?.takeIf { it in 0.0..100.0 } ?: return null
        val range = range(car, protocol)?.takeIf { it in 0..3000 } ?: return null
        val remaining = if (protocol == BydBatteryProtocol.CANFD) {
            remaining(car)?.takeIf { it in 0.0..300.0 } ?: return null
        } else canRemaining(car, percent) // CarLink
        val bms = car.getInt(CHARGING_DEVICE, BydVehicleField.BMS_STATE.sdkFid(car) ?: protocol.chargingStateId)
        return BydBatteryReading(percent, range, remaining, bms == BMS_CHARGING, protocol)
    }

    /**
     * CarLink: a DiLink 3 Tang EV (CAN) answers the CANFD address too: 62.3 kWh at 78 %, 79.9 kWh for
     * the 86.4 kWh pack (2026-12-18). Optional, as other CAN cars may not. A pack under
     * [MIN_CAN_PACK_KWH] is a plug-in hybrid or a wrong value, never a battery-electric BYD.
     */
    private fun canRemaining(car: BydCarApi, percent: Double): Double? =
        remaining(car)?.takeIf { it in 0.0..300.0 && percent > 0 && it / (percent / 100) >= MIN_CAN_PACK_KWH }

    /** CarLink: the BYD SDK's reading, else DiLink 5's TS car adapter's (only for the real car, not a test's fake). */
    fun read(context: Context, car: BydCarApi = BydCar): BydBatteryReading? =
        readSdk(context, car) ?: if (car === BydCar) tsReading() else null

    /**
     * CarLink: DiLink 5's TS car adapter. It reports no charging state, so a reading is never "charging"; a reading
     * without a range (no range getter and no average consumption yet) is no reading, as on the SDK path.
     */
    private fun tsReading(): BydBatteryReading? {
        val ts = com.carlink.byd.TsCarAdapter.battery() ?: return null
        val range = ts.rangeKm?.takeIf { it in 0..3000 } ?: return null
        return BydBatteryReading(ts.percent, range, ts.remainingKwh, charging = false)
    }

    private fun readSdk(context: Context, car: BydCarApi): BydBatteryReading? {
        if (!BydOutputSettings.legacyVehicleProbe(context)) return read(car)
        val cached = BydVehicleFieldStore.load(context)
            ?: return null
        val percentAddress = cached.result(BydVehicleField.SOC).address ?: return null
        val rangeAddress = cached.result(BydVehicleField.RANGE).address ?: return null
        val remainingAddress = cached.result(BydVehicleField.REMAINING_KWH).address
        val percent = percentAddress.read(car)?.takeIf { it in 0.0..100.0 } ?: return null
        val range = rangeAddress.read(car)?.toInt()?.takeIf { it in 0..3000 } ?: return null
        val measured = if (remainingAddress == null) null else {
            remainingAddress.read(car)?.takeIf { it in 0.0..300.0 } ?: return null
        }
        val bms = cached.result(BydVehicleField.BMS_STATE).address?.read(car)?.toInt()
        return BydBatteryReading(percent, range, measured, bms == BMS_CHARGING)
    }

    /**
     * What the iPhone gets. Full charge and full range are scaled up from the current values; below
     * 20 % the rounding of the percentage would make that scale jumpy, so [fullKwh] from an earlier,
     * higher reading is used when there is one.
     */
    fun snapshot(reading: BydBatteryReading, lowPercent: Int, fullKwh: Double?): VehicleStatusSnapshot {
        val fraction = reading.percent / 100
        val full = fullKwh ?: reading.remainingKwh?.let { if (fraction > 0) it / fraction else it }
        return VehicleStatusSnapshot(
            rangeKm = reading.rangeKm,
            rangeWarning = reading.percent <= lowPercent,
            batteryPercent = reading.percent,
            currentChargeWh = reading.remainingKwh?.let { (it * 1000).roundToLong() },
            maxChargeWh = full?.let { (it * 1000).roundToLong() },
            maxRangeKm = if (fraction > 0) (reading.rangeKm / fraction).roundToInt() else reading.rangeKm,
            charging = reading.charging,
        )
    }

    /** A full-charge estimate from [reading], when the percentage is high enough to trust it. */
    fun fullKwh(reading: BydBatteryReading): Double? =
        if (reading.percent >= 20) reading.remainingKwh?.div(reading.percent / 100) else null
}

/**
 * Optional: tells the iPhone the car's charge and range, so Apple Maps can warn about a low charge and
 * suggest chargers. Reads the battery every 30 s while the iPhone asks for vehicle status; the iAP2 loop
 * only takes the last reading, so it never waits for the car.
 */
internal object BydBatteryStatus : VehicleStatusProvider {
    private const val TAG = "DiPlay-BYD-Battery"
    private const val READ_MILLIS = 30_000L
    private const val IDLE_MILLIS = 2 * 60_000L

    @Volatile private var context: Context? = null
    private var started = false
    private val cache = BydBatteryCache(::now)
    private val readLock = Any()
    // Never hold this short cache-publication lock while reading fields or waiting on the car.
    private val publicationLock = Any()
    private var probePublicationGeneration = 0L
    @Volatile internal var readBattery: (Context) -> BydBatteryReading? = { app ->
        BydBattery.read(app)
            ?.also { BydNavigationOutputs.onBatteryRead?.let { hook -> runCatching { hook() } } } // CarLink (#115)
    }
    private val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "diplay-battery").apply { isDaemon = true }
    }
    @Volatile private var askedMillis = 0L

    @Synchronized
    fun start(appContext: Context) {
        context = appContext.applicationContext
        askedMillis = now()
        if (started) {
            // A reconnect after idle must not wait for the next 30-second tick.
            executor.execute(::poll)
        } else {
            started = true
            executor.scheduleWithFixedDelay(::poll, 0, READ_MILLIS, TimeUnit.MILLISECONDS)
        }
    }

    override fun snapshot(): VehicleStatusSnapshot? {
        askedMillis = now()
        val app = context ?: return null
        return cache.snapshot(BydOutputSettings.lowChargePercent(app))
    }

    private fun poll() {
        val app = context ?: return
        // Nobody asked for a while: the session ended. Read nothing until the next one.
        if (now() - askedMillis > IDLE_MILLIS) return
        read(app) { readBattery(app) }
    }

    /** Serialize both car readers without blocking snapshot() or the UI on a read. */
    fun read(appContext: Context, reader: () -> BydBatteryReading?): BydBatteryReading? = synchronized(readLock) {
        val generation = synchronized(publicationLock) { probePublicationGeneration }
        val reading = reader()
        synchronized(publicationLock) {
            // An accepted probe can publish while this car read is in flight. Its newer reading
            // must not be replaced by a poll that began with the previous field snapshot.
            if (generation == probePublicationGeneration) acceptReading(appContext, reading)
        }
        reading
    }

    /** Already-read data from an accepted field-store snapshot; never waits for a car read. */
    fun publishProbeReading(appContext: Context, reading: BydBatteryReading) = synchronized(publicationLock) {
        probePublicationGeneration += 1
        acceptReading(appContext, reading)
    }

    /** Caller holds [publicationLock]; neither the field store nor the car is consulted here. */
    private fun acceptReading(appContext: Context, reading: BydBatteryReading?) {
        context = appContext.applicationContext
        reading?.let { r -> BydNavigationOutputs.onBatteryPercent?.let { hook -> runCatching { hook(r.percent, r.charging) } } } // CarLink
        if (cache.accept(reading) && reading != null) {
            Log.i(TAG, "battery ${reading.percent} % range ${reading.rangeKm} km ${reading.remainingKwh} kWh charging=${reading.charging} protocol=${reading.protocol}")
        }
    }

    private fun now() = SystemClock.elapsedRealtime()
}

/** Atomically publishes the reading, timestamp and capacity estimate across both car readers. */
internal class BydBatteryCache(private val now: () -> Long) {
    private var latest: BydBatteryReading? = null
    private var latestMillis = 0L
    private var fullKwh: Double? = null

    @Synchronized
    fun accept(reading: BydBatteryReading?): Boolean {
        if (reading == null) {
            latest = null
            fullKwh = null
            return false
        }
        if (latest?.protocol != reading.protocol) fullKwh = null
        val changed = latest?.let {
            it.protocol != reading.protocol || it.percent.roundToInt() != reading.percent.roundToInt() || it.charging != reading.charging
        } != false
        BydBattery.fullKwh(reading)?.let { fullKwh = it }
        latest = reading
        latestMillis = now()
        return changed
    }

    @Synchronized
    fun snapshot(lowPercent: Int): VehicleStatusSnapshot? {
        val reading = latest ?: return null
        if (now() - latestMillis > 3 * 60_000L) return null
        return BydBattery.snapshot(reading, lowPercent, fullKwh)
    }
}
