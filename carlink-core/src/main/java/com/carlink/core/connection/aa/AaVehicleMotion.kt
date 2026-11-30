package com.carlink.core.connection.aa

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.carlink.core.ev.ProtoWriter
import kotlin.math.roundToInt

/**
 * ":aa" process: the car's speed, gear and parking brake for Android Auto (sensors 3, 8 and 7),
 * from the main process's [AaProtocol.COMMAND_MOTION] readings. Announced only when the start
 * command asks for it ([AaProtocol.EXTRA_MOTION]); the driving status stays DiAuto's own.
 *
 * Android Auto checks these against the driving status, so a moving car may lock what a factory
 * head unit locks while driving (aa-proxy-rs zeroes them for video in motion).
 */
object AaVehicleMotion {
    private const val TAG = "CarLink-Motion"
    internal const val SENSOR_SPEED = 3
    internal const val SENSOR_PARKING_BRAKE = 7
    internal const val SENSOR_GEAR = 8
    internal val SENSORS = intArrayOf(SENSOR_SPEED, SENSOR_GEAR, SENSOR_PARKING_BRAKE)
    /** A reading older than this is not sent: the main process stopped reading the car. */
    const val FRESH_MILLIS = 5_000L

    /** Android Auto's GearData.GEAR numbers. */
    internal enum class Gear(val wire: Int) { PARK(101), REVERSE(102), NEUTRAL(0), DRIVE(100) }

    internal data class Reading(val metersPerSecond: Double?, val gear: Gear?, val parkingBrake: Boolean?, val takenAtMillis: Long)

    @Volatile private var enabled = false
    @Volatile private var reading: Reading? = null
    private val senders = HashMap<Int, (Int, ByteArray) -> Boolean>()

    /** From a start command's extras. */
    fun configure(intent: Intent) {
        enabled = intent.getBooleanExtra(AaProtocol.EXTRA_MOTION, false)
        if (!enabled) reading = null
    }

    @Synchronized
    fun clear() {
        enabled = false
        reading = null
        senders.clear()
    }

    /** The sensors to announce this session (empty when off). */
    fun sensorTypes(): IntArray {
        synchronized(this) { senders.clear() }
        return if (enabled) SENSORS else intArrayOf()
    }

    fun onSensorStarted(type: Int, send: (type: Int, sensorBatch: ByteArray) -> Boolean) {
        if (type !in SENSORS || !enabled) return
        synchronized(this) { senders[type] = send }
        Log.i(TAG, "the phone started sensor $type")
        send(type)
    }

    /** A [AaProtocol.COMMAND_MOTION]. */
    fun onReading(intent: Intent) {
        if (!enabled) return
        val next = readingFrom(intent) ?: return
        val before = reading
        reading = next
        runCatching {
            if (before?.metersPerSecond != next.metersPerSecond) send(SENSOR_SPEED)
            if (before?.gear != next.gear) send(SENSOR_GEAR)
            if (before?.parkingBrake != next.parkingBrake) send(SENSOR_PARKING_BRAKE)
        }.onFailure { Log.w(TAG, "send failed: $it") }
    }

    @Synchronized
    private fun send(type: Int) {
        val sender = senders[type] ?: return
        val now = reading?.takeIf { SystemClock.elapsedRealtime() - it.takenAtMillis <= FRESH_MILLIS } ?: return
        val batch = batch(type, now) ?: return
        sender(type, batch)
    }

    /** The encoded `SensorBatch` for [type], or null when the reading lacks it (internal for tests). */
    internal fun batch(type: Int, now: Reading): ByteArray? = when (type) {
        SENSOR_SPEED -> now.metersPerSecond?.let { mps ->
            ProtoWriter().message(SENSOR_SPEED) { int32(1, (mps.coerceAtLeast(0.0) * 1000).roundToInt()) } // speed_e3: m/s × 1000
        }
        SENSOR_GEAR -> now.gear?.let { gear -> ProtoWriter().message(SENSOR_GEAR) { int32(1, gear.wire) } }
        SENSOR_PARKING_BRAKE -> now.parkingBrake?.let { on -> ProtoWriter().message(SENSOR_PARKING_BRAKE) { bool(1, on) } }
        else -> null
    }?.toByteArray()

    internal fun readingFrom(intent: Intent): Reading? {
        val speed = if (intent.hasExtra(AaProtocol.EXTRA_SPEED_MPS)) intent.getDoubleExtra(AaProtocol.EXTRA_SPEED_MPS, 0.0).takeIf { it in 0.0..100.0 } else null
        val gear = intent.getStringExtra(AaProtocol.EXTRA_GEAR)?.let { name -> Gear.entries.firstOrNull { it.name == name } }
        val brake = if (intent.hasExtra(AaProtocol.EXTRA_PARKING_BRAKE)) intent.getBooleanExtra(AaProtocol.EXTRA_PARKING_BRAKE, false) else null
        if (speed == null && gear == null && brake == null) return null
        return Reading(speed, gear, brake, intent.getLongExtra(AaProtocol.EXTRA_MOTION_TAKEN_AT, SystemClock.elapsedRealtime()))
    }
}

/** ":aa": DiAuto's one vehicle-sensor hook, shared by the EV ([AaVehicleEnergy]) and [AaVehicleMotion]. */
object AaVehicleSensors : com.andrerinas.openheadunit.HostIntegration.VehicleSensors {
    override fun discovery(): com.andrerinas.openheadunit.HostIntegration.SensorDiscovery? {
        val ev = AaVehicleEnergy.discovery()
        val motion = AaVehicleMotion.sensorTypes()
        if (ev == null && motion.isEmpty()) return null
        return com.andrerinas.openheadunit.HostIntegration.SensorDiscovery(
            (ev?.sensorTypes ?: intArrayOf()) + motion, ev?.fuelTypes ?: intArrayOf(), ev?.connectorTypes ?: intArrayOf())
    }

    override fun onSensorStarted(type: Int, send: (type: Int, sensorBatch: ByteArray) -> Boolean) {
        AaVehicleEnergy.onSensorStarted(type, send)
        AaVehicleMotion.onSensorStarted(type, send)
    }
}
