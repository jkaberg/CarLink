package com.shilapi.xcertplay.hud

import android.content.Context
import android.os.SystemClock
import com.carlink.byd.BydCar // CarLink
import com.carlink.byd.BydCarApi // CarLink
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Ordinary readouts only. Never substitutes for the cluster's native warning states. */
data class ClusterVehicleReading(
    val gear: String? = null,
    val batteryPercent: Double? = null,
    val rangeKm: Int? = null,
    val gearAt: Long = 0,
    val batteryAt: Long = 0,
) {
    fun fresh(now: Long): ClusterVehicleReading = copy(
        gear = gear.takeIf { now - gearAt in 0..3_000 },
        batteryPercent = batteryPercent.takeIf { now - batteryAt in 0..15_000 },
        rangeKm = rangeKm.takeIf { now - batteryAt in 0..15_000 },
    )
}

object BydClusterVehicleReader {
    fun observe(context: Context, changed: (ClusterVehicleReading) -> Unit): () -> Unit {
        val app = context.applicationContext
        BydCar.install(app) // CarLink
        val worker = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "diplay-cluster-vehicle").apply { isDaemon = true }
        }
        var reading = ClusterVehicleReading()
        var nextBatteryAt = 0L
        val poll = worker.scheduleWithFixedDelay({
            // Timestamp the beginning of each read, so a slow response cannot revive old data.
            val gearAt = SystemClock.elapsedRealtime()
            val gear = runCatching {
                if (BydOutputSettings.legacyVehicleProbe(app) &&
                    BydVehicleFieldStore.load(app)?.gearSupported != true) null
                else BydWheelSpeed.gear(BydWheelSpeed.gearAddress(app).read(BydCar)?.toInt())?.letter?.toString()
            }.getOrNull()
            reading = reading.copy(gear = gear, gearAt = gearAt)
            if (gearAt >= nextBatteryAt) {
                val batteryAt = SystemClock.elapsedRealtime()
                val battery = runCatching { readBattery(app, BydCar) }
                    .getOrDefault(null to null)
                reading = reading.copy(batteryPercent = battery.first, rangeKm = battery.second, batteryAt = batteryAt)
                nextBatteryAt = batteryAt + 10_000
            }
            changed(reading.fresh(SystemClock.elapsedRealtime()))
        }, 0, 1, TimeUnit.SECONDS)
        return {
            poll.cancel(false)
            worker.shutdown()
        }
    }

    private fun readBattery(context: Context, car: BydCarApi): Pair<Double?, Int?> {
        if (BydOutputSettings.legacyVehicleProbe(context)) {
            val fields = BydVehicleFieldStore.load(context)
            return plausibleBattery(
                fields?.result(BydVehicleField.SOC)?.takeIf { it.supported }?.address?.read(car),
                fields?.result(BydVehicleField.RANGE)?.takeIf { it.supported }?.address?.read(car)?.toInt(),
            )
        }
        val protocol = BydBattery.protocol() ?: return null to null
        return readBattery(car, protocol)
    }

    internal fun readBattery(car: BydCarApi, protocol: BydBatteryProtocol): Pair<Double?, Int?> =
        plausibleBattery(BydBattery.percent(car, protocol), BydBattery.range(car, protocol))

    private fun plausibleBattery(percent: Double?, range: Int?): Pair<Double?, Int?> =
        percent?.takeIf { it.isFinite() && it in 0.0..100.0 } to range?.takeIf { it in 0..3000 }
}
