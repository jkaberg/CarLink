package com.carlink.core.connection.aa

import com.carlink.core.core.Engine
import com.carlink.core.settings.ConnectionMethod
import com.carlink.core.settings.WirelessPath

/** The band the car's saved access point is set to, as far as a normal app can read it. */
enum class ApBandKnown(val token: String) {
    GHZ_2_4("2.4ghz"),
    GHZ_5("5ghz"),

    /** The saved configuration lets the radio choose (legacy -1, SoftAp with 2.4 GHz among the bands). */
    ANY("any"),

    /** Android 10 hides the stored AP configuration from apps targeting 29+; so does most firmware. */
    UNKNOWN("unknown"),
    ;

    companion object {
        /** `WifiConfiguration.apBand` (hidden, below API 30): 0 = 2.4 GHz, 1 = 5 GHz, -1 = any. */
        fun fromLegacy(apBand: Int?): ApBandKnown = when (apBand) {
            0 -> GHZ_2_4
            1 -> GHZ_5
            -1 -> ANY
            else -> UNKNOWN
        }

        /** `SoftApConfiguration.getBand()` (API 30+): a mask, 1 = 2.4 GHz, 2 = 5 GHz, 4 = 6 GHz. */
        fun fromSoftAp(band: Int?): ApBandKnown = when {
            band == null || band <= 0 -> UNKNOWN
            band == 1 -> GHZ_2_4
            band and 1 != 0 -> ANY // 2.4 GHz is among the allowed bands: the radio may pick it
            else -> GHZ_5
        }
    }
}

/**
 * Whether Android Auto's automatic wireless order tries the car's own hotspot first (experiment
 * `aa-car-hotspot`, docs/perf/OFFICIAL_AA_RECEIVER.md finding 1). Pure: [Inputs] in, one
 * [Decision] with the reason that goes into the `PERF aahotspot decision` line out.
 *
 * What a normal app cannot do on Android 10: choose the AP's band (`setWifiApConfiguration` and
 * `setSoftApConfiguration` need the signature OVERRIDE_WIFI_CONFIG / NETWORK_SETTINGS) or read it
 * back (`getWifiApConfiguration` throws for target SDK 29+). So the band is whatever the car's
 * saved hotspot configuration holds, and an unreadable band is let through, labelled `unknown`:
 * the session's `PERF aahotspot link` lines then say what the radio did.
 */
object AaCarHotspotPolicy {
    data class Inputs(
        val experimentOn: Boolean,
        val byd: Boolean,
        val engine: Engine,
        val method: ConnectionMethod,
        /** Name and password are known: typed, or read from the system while the AP is up. */
        val credentialsKnown: Boolean,
        /** The car's hotspot is on now; null when the firmware does not say (then it is not tried). */
        val hotspotOn: Boolean?,
        /** CarLink may and can switch it on itself (driver's "Switch the car hotspot on", WRITE_SETTINGS). */
        val canStart: Boolean,
        val band: ApBandKnown,
        /** `WifiManager.is5GHzBandSupported`; null when it cannot be asked. */
        val radio5Ghz: Boolean?,
    )

    data class Decision(val first: Boolean, val why: String)

    /**
     * Whether a connected [path] becomes the phone's "last working" path. The experiment's hotspot
     * does not: remembered, it would put the hotspot first in control, killed and normal-build
     * sessions, without the trial's fall-back, and contaminate the A/B.
     */
    fun remembersPath(engine: Engine, path: WirelessPath, trialActive: Boolean): Boolean =
        !(engine == Engine.ANDROID_AUTO && path == WirelessPath.CAR_HOTSPOT && trialActive)

    fun decide(i: Inputs): Decision {
        fun no(why: String) = Decision(false, why)
        return when {
            !i.experimentOn -> no("experiment-off")
            i.engine != Engine.ANDROID_AUTO -> no("not-android-auto")
            !i.byd -> no("not-byd")
            i.method != ConnectionMethod.AUTOMATIC -> no("method-not-automatic")
            !i.credentialsKnown -> no("no-credentials")
            i.radio5Ghz == false -> no("radio-lacks-5ghz")
            i.band == ApBandKnown.GHZ_2_4 -> no("ap-on-2.4ghz")
            i.hotspotOn == true -> Decision(true, "ap-on-band-${i.band.token}")
            // Pre-flight only starts tethering for an AP known to be off; "unknown" would just run.
            i.hotspotOn == null -> no("ap-state-unknown")
            i.canStart -> Decision(true, "will-start-band-${i.band.token}")
            else -> no("ap-off-cannot-start")
        }
    }
}

/** What the station (client) Wi-Fi was doing: how many networks, and the first one's frequency. */
data class StationState(val networks: Int, val mhz: Int) {
    fun token() = "$networks@${if (mhz > 0) mhz else "-"}"
}

/**
 * Counts what the hotspot watch saw in one window and formats the rolling
 * `PERF aahotspot link` line. Primitives only; the watch samples once a second.
 */
class AaHotspotWindow {
    private var samples = 0
    private var apDown = 0
    private var stationUp = 0
    private var stationChanges = 0
    private var lastStation = -1
    private var lastMhz = 0

    fun add(apOn: Boolean?, station: StationState) {
        samples++
        if (apOn == false) apDown++
        if (station.networks > 0) stationUp++
        if (lastStation >= 0 && station.networks != lastStation) stationChanges++
        lastStation = station.networks
        lastMhz = station.mhz
    }

    val isEmpty get() = samples == 0

    /** `n=5 apDown=0 stationUp=5 stationChanges=0 stationMhz=5180`, then resets the counters. */
    fun drain(): String {
        val line = "n=$samples apDown=$apDown stationUp=$stationUp stationChanges=$stationChanges stationMhz=$lastMhz"
        samples = 0; apDown = 0; stationUp = 0; stationChanges = 0
        return line
    }
}
