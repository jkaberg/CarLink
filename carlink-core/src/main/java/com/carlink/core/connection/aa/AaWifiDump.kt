package com.carlink.core.connection.aa

import android.content.Context
import com.shilapi.xcertplay.adb.AdbKeys
import com.shilapi.xcertplay.adb.LocalAdb
import kotlin.concurrent.thread

/**
 * What `dumpsys wifi` says about the access point and the station, from the Android 10 (Q) AOSP
 * format. Every field is optional: a missing or unparsable one is "unknown", never a guess.
 *
 * Sources (android-10.0.0_r47):
 * - `SoftApManager.dump()` prints, after the header `--Dump of SoftApManager--`, the lines
 *   `mIfaceIsUp: `, `mApConfig.SSID: `, `mApConfig.apBand: ` (WifiConfiguration.apBand: 0 = 2.4 GHz,
 *   1 = 5 GHz, -1 = any), `mApConfig.hiddenSSID: `, `mNumAssociatedStations: `,
 *   `mReportedFrequency: ` and `mReportedBandwidth: ` (MHz and the SoftApInfo bandwidth code).
 *   Q's dump has no `apChannel` line (it exists on WifiConfiguration but is not dumped), and
 *   `mApConfig: null` replaces the three `mApConfig.` lines when there is none.
 * - `WifiInfo.toString()` prints `SSID: x, BSSID: x, MAC: x, Supplicant state: COMPLETED, RSSI: n,
 *   Link speed: nMbps, ..., Frequency: nMHz, Net ID: n, ...`; `ClientModeImpl.dump()` prints it as
 *   the `mWifiInfo` line (that dump line was not re-read from the source; the parser therefore looks
 *   for the `Supplicant state:` and `Frequency:` labels wherever they are).
 *
 * NOT yet checked against a real BYD's output.
 */
data class WifiDump(
    val apSection: Boolean,
    val apBand: ApBandKnown,
    val apMhz: Int?,
    val apBandwidth: Int?,
    val apClients: Int?,
    val apIfaceUp: Boolean?,
    val stationState: String?,
    val stationMhz: Int?,
) {
    /** One line fragment for the PERF lines; never a name or an address. */
    fun token() = "apBand=${apBand.token} apMhz=${apMhz ?: "-"} apBw=${apBandwidth ?: "-"} apClients=${apClients ?: "-"} " +
        "apIfaceUp=${apIfaceUp ?: "-"} stationState=${stationState ?: "-"} stationMhz=${stationMhz ?: "-"}"

    companion object {
        /** The only lines the probe asks for, so the reply stays small. */
        const val SHELL = "dumpsys wifi | grep -E 'Dump of SoftApManager|mIfaceIsUp|mApConfig|mNumAssociatedStations|mReportedFrequency|mReportedBandwidth|Supplicant state'"

        fun parse(text: String): WifiDump {
            val lines = text.lineSequence().map { it.trim() }.toList()
            val header = lines.indexOfFirst { it.startsWith("--Dump of SoftApManager--") }
            val ap = if (header >= 0) lines.drop(header + 1) else emptyList()
            fun apInt(key: String) = ap.firstNotNullOfOrNull { Regex("^${Regex.escape(key)}:\\s*(-?\\d+)\\s*$").find(it)?.groupValues?.get(1)?.toIntOrNull() }
            val up = ap.firstNotNullOfOrNull { Regex("^mIfaceIsUp:\\s*(true|false)\\s*$").find(it)?.groupValues?.get(1)?.toBooleanStrictOrNull() }
            val freq = apInt("mReportedFrequency")?.takeIf { it > 0 } // -1 until the radio reports one
            val info = lines.firstOrNull { "Supplicant state:" in it }
            return WifiDump(
                apSection = header >= 0,
                apBand = ApBandKnown.fromLegacy(apInt("mApConfig.apBand")),
                apMhz = freq,
                apBandwidth = apInt("mReportedBandwidth")?.takeIf { it >= 0 },
                apClients = apInt("mNumAssociatedStations"),
                apIfaceUp = up,
                stationState = info?.let { Regex("Supplicant state:\\s*([A-Z_]+)").find(it)?.groupValues?.get(1) },
                stationMhz = info?.let { Regex("Frequency:\\s*(\\d+)\\s*MHz").find(it)?.groupValues?.get(1)?.toIntOrNull() }?.takeIf { it > 0 },
            )
        }
    }
}

/**
 * Reads [WifiDump] through the head unit's local ADB shell, only where the driver has approved it
 * already (`connect(mayAsk = false)`, so no dialog can appear). Read only: it writes nothing and
 * never toggles Wi-Fi. Blocking: call it from a worker thread. [TIMEOUT_MILLIS] bounds it.
 */
class AaWifiAdbProbe(context: Context) {
    private val app = context.applicationContext

    class Result(val access: LocalAdb.Access?, val dump: WifiDump?)

    fun read(): Result {
        val result = java.util.concurrent.atomic.AtomicReference(Result(null, null))
        val adb = java.util.concurrent.atomic.AtomicReference<LocalAdb?>(null)
        // Everything, the key pair's first generation and save included, runs inside the bound.
        val worker = thread(name = "carlink-aa-wifidump") {
            result.set(runCatching {
                LocalAdb(AdbKeys.load(app)).also { adb.set(it) }.use {
                    val access = it.connect(mayAsk = false)
                    val text = if (access == LocalAdb.Access.READY) it.shell(WifiDump.SHELL, 4_000) else null
                    Result(access, text?.let(WifiDump::parse))
                }
            }.getOrDefault(Result(null, null)))
        }
        worker.join(TIMEOUT_MILLIS)
        if (worker.isAlive) {
            adb.get()?.cancelPendingOperations()
            return Result(null, null)
        }
        return result.get()
    }

    companion object {
        const val TIMEOUT_MILLIS = 6_000L
    }
}
