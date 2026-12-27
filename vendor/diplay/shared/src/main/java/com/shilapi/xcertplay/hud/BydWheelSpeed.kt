package com.shilapi.xcertplay.hud

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.carlink.byd.BydCar // CarLink
import com.carlink.byd.BydCarApi // CarLink
import com.shilapi.xcertplay.transport.VehicleGear
import com.shilapi.xcertplay.transport.VehicleSpeedReading
import com.shilapi.xcertplay.transport.VehicleSpeedSample
import com.shilapi.xcertplay.transport.VehicleSpeedSource
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * CarLink: speed and gear through the BYD SDK in this process. The ids are BYD SDK 1.0.5's speed (km/h)
 * and gearbox devices; on DiLink 5.0 they read 0.0 and 1 while parked.
 */
internal object BydWheelSpeed {
    fun speedAddress(context: Context, car: BydCarApi = BydCar): BydReadAddress = // float km/h
        address(context, BydVehicleField.SPEED, car)

    fun gearAddress(context: Context, car: BydCarApi = BydCar): BydReadAddress = // 1 P, 2 R, 3 N, 4 D
        address(context, BydVehicleField.GEAR, car)

    private fun address(context: Context, field: BydVehicleField, car: BydCarApi): BydReadAddress =
        (if (BydOutputSettings.legacyVehicleProbe(context)) {
            BydVehicleFieldStore.load(context)?.result(field)?.address
        } else null) ?: BydVehicleFieldStore.defaultAddress(field, car)

    /** CarLink: km/h from the BYD SDK, else DiLink 5's TS car adapter (only for the real car, not a test's fake). */
    fun speedKmh(context: Context, car: BydCarApi = BydCar): Double? =
        speedAddress(context, car).read(car) ?: if (car === BydCar) com.carlink.byd.TsCarAdapter.speedKmh() else null

    /** CarLink: the gearbox code from the BYD SDK, else DiLink 5's TS car adapter (1 P, 3 N, 4 D; never R). */
    fun gearCode(context: Context, car: BydCarApi = BydCar): Int? =
        gearAddress(context, car).read(car)?.toInt() ?: if (car === BydCar) com.carlink.byd.TsCarAdapter.gearCode() else null

    fun metersPerSecond(kmh: Double?): Double? = kmh?.takeIf { it in 0.0..300.0 }?.div(3.6)

    fun gear(code: Int?): VehicleGear? = when (code) {
        1 -> VehicleGear.PARK
        2 -> VehicleGear.REVERSE
        3 -> VehicleGear.NEUTRAL
        4, 5, 6 -> VehicleGear.DRIVE // M and S are forward selector positions on older SDKs.
        else -> null
    }
}

/**
 * Optional: wheel speed for the iPhone's dead reckoning in tunnels. Reads the
 * speed four times a second and the gear once a second, only while the iPhone asks for location.
 */
internal object BydWheelSpeedSource : VehicleSpeedSource {
    private const val TAG = "DiPlay-BYD-Speed"
    private const val READ_MILLIS = 250L
    private const val GEAR_EVERY_READS = 4
    private const val MAX_SAMPLES = 40

    internal var car: BydCarApi = BydCar // CarLink: a fake in tests
    private var context: Context? = null
    private var executor: ScheduledExecutorService? = null
    private val samples = ArrayList<VehicleSpeedSample>()
    private var gear: VehicleGear? = null
    private var reads = 0
    private var readLog = WheelSpeedReads()
    private var firstSampleLogged = false

    fun attach(appContext: Context) = apply { context = appContext.applicationContext }

    @Synchronized
    override fun start() {
        if (executor != null) return
        samples.clear()
        gear = null
        reads = 0
        readLog = WheelSpeedReads()
        firstSampleLogged = false
        executor = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "diplay-wheel-speed").apply { isDaemon = true }
        }.also { it.scheduleWithFixedDelay(::poll, 0, READ_MILLIS, TimeUnit.MILLISECONDS) }
        Log.i(TAG, "wheel speed started")
    }

    override fun stop() {
        val running = synchronized(this) { executor.also { executor = null } } ?: return
        running.shutdown()
        Log.i(TAG, "wheel speed stopped")
    }

    @Synchronized
    override fun drain(): VehicleSpeedReading? {
        val current = gear ?: return null
        if (samples.isEmpty()) return null
        return VehicleSpeedReading(current, samples.toList()).also { samples.clear() }
    }

    @Synchronized
    override fun status(): String = readLog.describe(BydCar.state.name, gear)

    private fun poll() {
        val app = context ?: return
        if (reads++ % GEAR_EVERY_READS == 0) {
            val reply = BydWheelSpeed.gearCode(app, car) // CarLink: + DiLink 5's TS car adapter
            val read = BydWheelSpeed.gear(reply)
            synchronized(this) { readLog.gear(reply, read) }
            read?.let { next ->
                val changed = synchronized(this) { (gear != next).also { gear = next } }
                if (changed) Log.i(TAG, "gear $next")
            }
        }
        val before = SystemClock.elapsedRealtime()
        val reply = BydWheelSpeed.speedKmh(app, car) // CarLink: + DiLink 5's TS car adapter
        val read = BydWheelSpeed.metersPerSecond(reply)
        synchronized(this) { readLog.speed(reply, read) }
        val speed = read ?: return
        val sample = VehicleSpeedSample((before + SystemClock.elapsedRealtime()) / 2, speed)
        synchronized(this) {
            if (samples.size == MAX_SAMPLES) samples.removeAt(0)
            samples += sample
        }
        if (!firstSampleLogged) {
            firstSampleLogged = true
            Log.i(TAG, "first wheel speed ${"%.1f".format(speed * 3.6)} km/h")
        }
    }
}

/**
 * What the wheel-speed reads returned since the source started. A DiLink 4.0 sent no speed for a whole drive
 * (#807) and the report could not say whether the speed or the gear read failed, or what the car answered.
 */
internal class WheelSpeedReads {
    private var speedReads = 0
    private var speedValues = 0
    private var speedReply: String? = null
    private var gearReply: String? = null

    fun speed(reply: Number?, value: Double?) {
        speedReads++
        if (value != null) speedValues++ else if (speedReply == null) speedReply = shown(reply)
    }

    fun gear(reply: Number?, value: VehicleGear?) {
        if (value == null && gearReply == null) gearReply = shown(reply)
    }

    /** [gear] is the latest gear read; the first unreadable reply of each read is kept, a missing one as none. */
    fun describe(car: String, gear: VehicleGear?): String = buildString {
        append("car=").append(car).append(" speed=").append(speedValues).append('/').append(speedReads)
        append(" gear=").append(gear?.letter ?: "none")
        if (speedValues < speedReads) append(" speedReply=").append(speedReply)
        if (gear == null) append(" gearReply=").append(gearReply ?: "none")
    }

    private fun shown(reply: Number?): String = reply?.toString() ?: "none"
}
