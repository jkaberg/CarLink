package com.shilapi.xcertplay.hud

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.carlink.byd.BydCar // CarLink
import com.carlink.byd.BydCarApi // CarLink
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** The four tyres in the order front left, front right, rear left, rear right; null where the car gave nothing usable. */
data class BydTyreReading(val pressureKpa: List<Int?>, val temperatureC: List<Int?>)

/**
 * Tyre pressure and temperature through the BYD SDK in this process (CarLink), read only. Pressure comes from the
 * tyre device (1016), whose addresses are the same in the BYD SDK catalogs seen so far; temperature from the
 * instrument device (1007) on CAN-FD firmware. On my Tang (DiLink 5) both match what the cluster's TPMS page shows.
 */
internal object BydTyres {
    private const val TYRE_DEVICE = 1016
    private val PRESSURE_IDS = listOf(-1728052956, -1728052952, -1728052948, -1728052944)
    private const val INSTRUMENT_DEVICE = 1007
    private val TEMPERATURE_IDS = listOf(1246797848, 1246797860, 1246797872, 1246797884)

    fun read(car: BydCarApi): BydTyreReading? {
        val pressure = PRESSURE_IDS.map { id -> car.getInt(TYRE_DEVICE, id)?.let(::plausiblePressure) }
        if (pressure.all { it == null }) return null
        val temperature = TEMPERATURE_IDS.map { id -> car.getInt(INSTRUMENT_DEVICE, id)?.let(::plausibleTemperature) }
        return BydTyreReading(pressure, temperature)
    }

    fun plausiblePressure(kpa: Int): Int? = kpa.takeIf { it in 50..600 }

    fun plausibleTemperature(celsius: Int): Int? = celsius.takeIf { it in -50..150 }
}

/**
 * Reads the tyres every few seconds while something shows them (the side panel), and keeps the latest reading.
 * On a head unit without BYD car data (CarLink) it stops and does not start again.
 */
object BydTyreStatus {
    private const val TAG = "DiPlay-BYD-Tyres"
    private const val READ_MILLIS = 10_000L
    private const val STALE_MILLIS = 60_000L
    private val NO_CAR_DATA = setOf(BydCar.State.MISSING, BydCar.State.REFUSED, BydCar.State.BROKEN) // CarLink

    private val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "diplay-tyres").apply { isDaemon = true }
    }
    private var task: ScheduledFuture<*>? = null
    @Volatile private var latest: BydTyreReading? = null
    @Volatile private var latestMillis = 0L
    @Volatile private var noService = false

    @Synchronized
    fun start(context: Context) {
        if (task != null || noService) return
        BydCar.install(context) // CarLink
        task = executor.scheduleWithFixedDelay({ poll() }, 0, READ_MILLIS, TimeUnit.MILLISECONDS)
    }

    @Synchronized
    fun stop() {
        task?.cancel(false)
        task = null
    }

    /** The latest reading, or null when there is none or it is older than a minute. */
    fun latest(): BydTyreReading? = latest?.takeIf { SystemClock.elapsedRealtime() - latestMillis <= STALE_MILLIS }

    private fun poll() {
        val reading = runCatching { BydTyres.read(BydCar) }.getOrNull()
        if (reading == null) {
            if (BydCar.state in NO_CAR_DATA) {
                noService = true
                Log.i(TAG, "no BYD car data; tyres are not read")
                stop()
            }
            return
        }
        if (reading != latest) Log.i(TAG, "tyres kPa ${reading.pressureKpa} °C ${reading.temperatureC}")
        latest = reading
        latestMillis = SystemClock.elapsedRealtime()
    }
}
