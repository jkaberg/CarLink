package com.carlink.core.connection

import com.carlink.core.core.Engine
import com.carlink.core.core.Transport
import com.carlink.core.settings.WirelessPath

/**
 * Experiment `p2p-keep-group` (docs/perf/LEDGER.md): the Wi-Fi Direct group stays up for the drive.
 * BYD's own receivers keep one 5 GHz hotspot up and re-dial only Bluetooth; CarLink built a group
 * per try (10-20 s, maybe another band). Pure rules, so the host tests cover them; the sessions
 * and the engines act on them (SessionManager, the adapters, DiPlay's P2pKeepGroup, DiAuto's
 * keepWifiDirectGroupOnStop).
 */
object P2pKeep {
    /** A kept group is removed after this long with no session and no retry. */
    const val IDLE_MILLIS = 10 * 60_000L

    /** Channel 36, the bottom of UNII-1: 5 GHz, not DFS. Asked for first while the car's own Wi-Fi is not joined. */
    const val FIXED_MHZ = 5180

    const val FIRST_API = 29

    /** Why a kept group goes. */
    enum class Release(val label: String) {
        IDLE("idle"), SCREEN_OFF("screen-off"), DRIVER("driver-disconnect"), OTHER_ENGINE("other-engine"),
        OTHER_PATH("other-path"), APP_STOP("app-stop"), STALE("stale"),
    }

    /** The experiment applies to this plan: wireless over Wi-Fi Direct, not self mode, API 29 or newer. */
    fun applies(armed: Boolean, sdk: Int, transport: Transport, path: WirelessPath?, selfMode: Boolean): Boolean =
        armed && sdk >= FIRST_API && transport == Transport.WIRELESS && !selfMode && path == WirelessPath.WIFI_DIRECT

    /**
     * Whether the stop of a session leaves its group up. Not after the driver's own Disconnect
     * ([driver]: Android Auto has its 30 s grace, CarPlay removes it), and not when the group itself
     * is in doubt ([networkSuspect], a failed Wi-Fi set-up).
     */
    fun keepsOnStop(applies: Boolean, driver: Boolean, networkSuspect: Boolean): Boolean =
        applies && !driver && !networkSuspect

    /** A retry re-dials over Bluetooth only when the experiment applies and the kept group is still there. */
    fun redialsWithoutRebuild(applies: Boolean, groupKept: Boolean, networkSuspect: Boolean): Boolean =
        applies && groupKept && !networkSuspect

    /**
     * The 5 GHz frequency to ask the group for first, or 0 for "as before". Only with the experiment on,
     * API 29 or newer, and the head unit's own Wi-Fi not joined; a joined station keeps the
     * follow-the-station-channel behaviour. A refusing driver falls back to the engines' own ladder.
     */
    fun fixedFrequency(armed: Boolean, sdk: Int, stationConnected: Boolean): Int =
        if (armed && sdk >= FIRST_API && !stationConnected) FIXED_MHZ else 0

    /** A kept group that nothing has used for [IDLE_MILLIS]. */
    fun expired(keptSince: Long, now: Long): Boolean = now - keptSince >= IDLE_MILLIS

    /** The engine whose kept group a start of [next] must clear first (not the one that reuses it). */
    fun mustReleaseFor(kept: Engine?, next: Engine, reusesWifiDirect: Boolean): Boolean =
        kept != null && (kept != next || !reusesWifiDirect)

    /** `PERF p2pkeep ...`: one line per group event. [fields] are `key=value` pairs, never a name or passphrase. */
    fun line(event: String, engine: Engine, vararg fields: Pair<String, Any?>): String =
        "PERF p2pkeep event=$event engine=${engine.name.lowercase()}" +
            fields.joinToString("") { " ${it.first}=${it.second}" }

    /** The band label of a group frequency (MHz). */
    fun band(mhz: Int): String = when {
        mhz <= 0 -> "unknown"
        mhz in 5150..5895 -> "5GHz"
        else -> "2.4GHz"
    }
}
