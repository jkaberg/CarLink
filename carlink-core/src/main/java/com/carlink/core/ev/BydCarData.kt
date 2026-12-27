package com.carlink.core.ev

import android.os.SystemClock
import android.util.Log
import com.carlink.byd.BydCar
import com.carlink.byd.BydCarApi

/**
 * What CarLink reads from a BYD car next to DiPlay's battery reading (issue #115), through DiPlay's
 * one hook, `BydNavigationOutputs.onBatteryRead`: it runs on DiPlay's battery thread after each
 * battery reading. Reads go through the BYD SDK in this process ([BydCar]) by the SDK's own names first;
 * a head unit whose BYD system does not answer has no values. IDs, units and sources:
 * design/RESEARCH_2026-11_BYD_CAR_DATA.md.
 */
object BydCarData {
    private const val TAG = "CarLink-EV"
    private const val SOH_TRIES = 3
    // autoservice device types.
    private const val AC = 1000
    private const val BODYWORK = 1001
    private const val INSTRUMENT = 1007
    private const val STATISTIC = 1014

    data class Values(val outsideC: Int?, val sohPercent: Int?, val readAtMillis: Long)

    @Volatile var latest: Values? = null
        private set
    @Volatile private var soh: Int? = null
    @Volatile private var tries = 0

    /** The car's last battery reading, for Home's status strip; null until one arrives. */
    val battery = kotlinx.coroutines.flow.MutableStateFlow<com.carlink.core.status.BatteryReading?>(null)

    /** Installs the hooks; idempotent. */
    fun install(clock: () -> Long = SystemClock::elapsedRealtime) {
        com.shilapi.xcertplay.hud.BydNavigationOutputs.onBatteryPercent = { percent, charging ->
            battery.value = com.carlink.core.status.BatteryStatus.car(percent, charging)
        }
        com.shilapi.xcertplay.hud.BydNavigationOutputs.onBatteryRead = { onBatteryRead(clock()) }
    }

    /** Outside °C on every reading; SOH and the rated capacity once (a few tries), they hardly change. */
    internal fun onBatteryRead(at: Long, car: BydCarApi = BydCar) {
        val ids = order ?: idsInOrder(car).also { order = it }
        val outside = outsideC(car, ids)
        if (soh == null && tries < SOH_TRIES) {
            tries++
            soh = sohPercent(car, ids)
            Log.i(TAG, "state of health ${soh ?: "unread"} %, rated capacity ${ratedAh(car, ids) ?: "unread"}, outside ${outside ?: "unread"} °C, battery temperature ${batteryTempRaw(car) ?: "unread"} raw (${ids.first().source} ids first)")
        }
        latest = Values(outside, soh, at)
    }

    private fun idsInOrder(car: BydCarApi): List<Ids> {
        val detected = Ids.of(Ids::systemProperty)
        return Ids.order(detected, Ids.named(car::fid, detected ?: Ids.CANFD))
    }

    internal fun reset() {
        battery.value = null
        latest = null
        soh = null
        tries = 0
        order = null
    }

    /** The SDK's own ids first, then the detected protocol's, then the other's: an unknown or odd head unit still reads. */
    @Volatile private var order: List<Ids>? = null

    /**
     * The addresses CarLink reads: the A/C outside temperature (getTemprature(4), AC_TEMP_OUT), the instrument one
     * (getOutCarTemperature, INSTRUMENT_DD_OUT_TEMP), STATISTIC_BATTERY_HEALTHY_INDEX and BODYWORK_BATTERY_CAPACITY. The
     * instrument reads -10011 on a DiLink 3 Tang (CAN) and 0 on DiLink 5, so the A/C sensor backs it.
     */
    internal data class Ids(val source: String, val acOut: Int, val instrumentOut: Int, val soh: Int, val capacity: Int) {
        companion object {
            /** BYDAutoFeatureIds' values by bus protocol (the SDK sets them from isCanFD). */
            val CANFD = Ids("CAN-FD", 0x40400038, 0x4A503040, 0x44400028, 0x44500010)
            val CAN = Ids("CAN", 0x13B00038, 0x408, 0x44400828, 0x44500810)

            /** The SDK's names, as this firmware's BYDAutoFeatureIds resolves them; a missing name takes [fallback]'s. */
            fun named(fid: (String) -> Int?, fallback: Ids): Ids? {
                val ac = fid("Ac.AC_TEMP_OUT")
                val instrument = fid("Instrument.INSTRUMENT_DD_OUT_TEMP")
                val soh = fid("Statistic.STATISTIC_BATTERY_HEALTHY_INDEX")
                val capacity = fid("Bodywork.BODYWORK_BATTERY_CAPACITY")
                if (ac == null && instrument == null && soh == null && capacity == null) return null
                return Ids("SDK", ac ?: fallback.acOut, instrument ?: fallback.instrumentOut, soh ?: fallback.soh, capacity ?: fallback.capacity)
            }

            /** As DiPlay's BydBattery.protocol: ro.car.protocol, else sys.car.protocol (Tang, DiLink 5). */
            fun of(prop: (String) -> String?): Ids? {
                val value = prop("ro.car.protocol")?.trim()?.takeIf { it.isNotEmpty() } ?: prop("sys.car.protocol")?.trim()
                return when (value?.uppercase()) { "CANFD" -> CANFD; "CAN" -> CAN; else -> null }
            }

            fun order(detected: Ids?, named: Ids? = null): List<Ids> {
                val protocols = detected?.let { listOf(it) + (listOf(CANFD, CAN) - it) } ?: listOf(CANFD, CAN)
                return listOfNotNull(named) + protocols
            }

            /** This process's system property. */
            fun systemProperty(name: String): String? = runCatching {
                Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, name) as? String
            }.getOrNull()
        }
    }

    /**
     * Outside °C (whole °C): per protocol in [ids] order, the instrument, then the A/C sensor. A 0 is
     * kept only when nothing else answers (DiLink 5's instrument reads 0).
     */
    internal fun outsideC(car: BydCarApi, ids: List<Ids>): Int? {
        var zero: Int? = null
        for (set in ids) {
            for ((device, fid) in listOf(INSTRUMENT to set.instrumentOut, AC to set.acOut)) {
                val c = car.getInt(device, fid)?.takeIf { it in -40..60 } ?: continue
                if (c != 0) return c
                zero = 0
            }
        }
        return zero
    }

    /** State of health in whole %; under 50 is not a real pack (Kom-BYDMate's floor), PHEVs read nonsense. */
    internal fun sohPercent(car: BydCarApi, ids: List<Ids>): Int? = ids.firstNotNullOfOrNull { set ->
        car.getInt(STATISTIC, set.soh)?.takeIf { it in 50..100 }
    }

    /** BYDAutoBodyworkDevice.getBatteryCapacity: units unclear (118 on a Tang 86.4), so logged only. */
    internal fun ratedAh(car: BydCarApi, ids: List<Ids>): Int? = ids.firstNotNullOfOrNull { set ->
        car.getInt(BODYWORK, set.capacity)?.takeIf { it in 1..60000 && it !in setOf(254, 255) }
    }

    /** STATISTIC_AVERAGE_BATTERY_TEMP (Overdrive, BYDMate on CAN-FD): logged only, its scale on a CAN car is not confirmed. */
    private fun batteryTempRaw(car: BydCarApi): Int? {
        val id = car.fid("Statistic.STATISTIC_AVERAGE_BATTERY_TEMP") ?: car.fid("STATISTIC_AVERAGE_BATTERY_TEMP") ?: 1148190776
        return car.getInt(STATISTIC, id)
    }
}
