package com.carlink.core.connection.aa

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.carlink.core.core.Engine
import com.carlink.core.diagnostics.EventLog
import com.carlink.core.perf.Perf
import com.carlink.core.settings.ConnectionMethod
import com.carlink.core.settings.WifiEnvironment
import com.carlink.core.settings.WirelessPath
import com.andrerinas.openheadunit.utils.HotspotManager
import com.shilapi.xcertplay.network.CarHotspotStatus
import com.shilapi.xcertplay.network.CarHotspotTethering

/**
 * Experiment `aa-car-hotspot`: on a BYD, wireless Android Auto tries the car's own hotspot before
 * Wi-Fi Direct, so the one radio serves a single 5 GHz network instead of hopping between the home
 * 2.4 GHz network and the Wi-Fi Direct group (docs/perf/OFFICIAL_AA_RECEIVER.md finding 1).
 *
 * Main process only. It decides once per start ([decide]), starts the hotspot through the same
 * code CarPlay uses ([CarHotspotTethering.enable], only with the driver's "Switch the car hotspot
 * on"), and writes `PERF aahotspot` lines (docs/perf/LEDGER.md).
 *
 * It switches the hotspot off in one case only: when it switched the AP on itself and then gives
 * the hotspot up ([leave] on a fall-back, [abandon] when the attempt ended before the AP came up).
 * An AP that was already on, or that served a session, is never switched off (DiAuto runs with
 * `auto-enable-hotspot` false on this path, so the AP also stays up across a dropped session). It
 * never touches the station Wi-Fi except by waiting, up to [RELEASE_WAIT_MILLIS] in all, for it to
 * return after the AP went down.
 */
class AaCarHotspotTrial(context: Context, private val sink: (String) -> Unit = { EventLog.add(Perf.TAG, it) }) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val window = AaHotspotWindow()
    private var sampleCount = 0
    private var watching = false

    /** This start put the hotspot first because of the experiment: a problem moves on to the next path. */
    @Volatile var active = false
        private set
    private var startedAt = 0L

    private val adbProbe by lazy { AaWifiAdbProbe(app) }
    private val probing = java.util.concurrent.atomic.AtomicBoolean(false)

    /** The AP band `dumpsys wifi` last showed this process (only while the AP runs); UNKNOWN until then. */
    @Volatile private var adbBand = ApBandKnown.UNKNOWN

    /** This trial switched the AP on (it was off before): the only AP it may switch off again. */
    @Volatile internal var switchedOn = false

    /** The AP this trial switched on is being switched off: a new start sees "AP off, no trial" until it is done. */
    @Volatile var releasing = false
        private set
    private var wifiWasOn = false
    private var apUpAt = 0L

    fun decide(
        experimentOn: Boolean,
        byd: Boolean,
        engine: Engine,
        method: ConnectionMethod,
        credentialsKnown: Boolean,
        wifi: WifiEnvironment,
        autoStart: Boolean,
        expToken: String,
    ): Boolean {
        // Only where the experiment can apply; every other start does no work at all (no reflection).
        if (!(experimentOn && byd && engine == Engine.ANDROID_AUTO && method == ConnectionMethod.AUTOMATIC)) {
            active = false
            return false
        }
        if (releasing) {
            // Our own AP is still going down (and the station Wi-Fi coming back): not a hotspot to build on.
            active = false
            sink("PERF aahotspot decision first=false why=releasing-previous-ap $expToken")
            return false
        }
        val apConfigBand = readBand()
        // An app cannot read the band on Android 10; the shell can, once the driver approved local ADB.
        // The probe is off the main thread, so the first start of a process sees UNKNOWN (today's behaviour).
        val band = if (apConfigBand != ApBandKnown.UNKNOWN) apConfigBand else adbBand
        val bandSrc = when { apConfigBand != ApBandKnown.UNKNOWN -> "apconfig"; band != ApBandKnown.UNKNOWN -> "adb"; else -> "unreadable" }
        probe("decision")
        val radio5 = runCatching { app.getSystemService(WifiManager::class.java)?.is5GHzBandSupported() }.getOrNull()
        val canStart = autoStart && runCatching { CarHotspotTethering.permitted(app) && CarHotspotTethering.appStartSupported() }.getOrDefault(false)
        val decision = AaCarHotspotPolicy.decide(AaCarHotspotPolicy.Inputs(
            experimentOn = experimentOn, byd = byd, engine = engine, method = method,
            credentialsKnown = credentialsKnown, hotspotOn = wifi.carHotspotOn, canStart = canStart,
            band = band, radio5Ghz = radio5,
        ))
        active = decision.first
        startedAt = SystemClock.elapsedRealtime()
        apUpAt = if (wifi.carHotspotOn == true) startedAt else 0L
        // An AP that is no longer on is no longer ours to switch off.
        if (wifi.carHotspotOn != true) switchedOn = false
        run {
            sink("PERF aahotspot decision first=${decision.first} why=${decision.why} band=${band.token} " +
                "bandSrc=$bandSrc radio5=${radio5 ?: "unknown"} " +
                "apOn=${wifi.carHotspotOn ?: "unknown"} canStart=$canStart station=${station().token()} $expToken")
        }
        return decision.first
    }

    /** Switches the hotspot on (the driver's opt-in is checked by the caller) and reports how it went. */
    fun start(done: (Boolean) -> Unit): Boolean {
        val before = station()
        val began = SystemClock.elapsedRealtime()
        val wasOn = runCatching { CarHotspotStatus.isEnabled(app) }.getOrNull() == true
        wifiWasOn = runCatching { app.getSystemService(WifiManager::class.java)?.isWifiEnabled }.getOrNull() == true
        kotlin.concurrent.thread(name = "carlink-aa-hotspot") {
            val result = runCatching {
                CarHotspotTethering.enable(app, isCancelled = { false }, log = { EventLog.add("CarLink", it) })
            }.getOrNull()
            val up = result == CarHotspotTethering.Result.READY
            val now = SystemClock.elapsedRealtime()
            if (up) apUpAt = now
            probe("ap-up")
            if (up && !wasOn) switchedOn = true
            val after = station()
            sink("PERF aahotspot ap result=${result ?: "ERROR"} upMs=${now - began} sinceStartMs=${now - startedAt} " +
                "stationBefore=${before.token()} stationAfter=${after.token()} band=${readBand().token}")
            // The station can drop a moment after the AP is up: look again once it has settled.
            if (up) main.postDelayed({
                probe("ap+3s")
                sink("PERF aahotspot ap-settled stationAfter3s=${station().token()} apOn=${CarHotspotStatus.isEnabled(app) ?: "unknown"}")
            }, 3_000)
            done(up)
        }
        return true
    }

    /**
     * The trial hotspot is given up ([why]: pre-flight problems or the runtime failure): count the
     * kill-switch symptom, and switch the AP off again only if this trial switched it on, then wait
     * (bounded) for the station Wi-Fi to come back, so Wi-Fi Direct is not blocked by WIFI_OFF and
     * later sessions do not find the AP up. Returns true when [done] will be called after that work
     * (any thread); false when there was nothing to undo.
     */
    fun leave(why: String, next: WirelessPath?, done: () -> Unit): Boolean {
        val owned = switchedOn
        sink("PERF aahotspot fallback from=CAR_HOTSPOT to=${next ?: "none"} why=$why ownAp=$owned " +
            "sinceStartMs=${SystemClock.elapsedRealtime() - startedAt}")
        // The kill switch: a car whose hotspot cannot be used stops trying it from the next session.
        Perf.experiments?.reportSymptom("aa-car-hotspot", "hotspot unusable $why")
        if (!owned) return false
        return release(done)
    }

    /**
     * The attempt ended (the driver stopped, another start) before the switched-on AP was used: undo
     * our own switch-on so the car is not left changed. Not a symptom, the hotspot did nothing wrong.
     */
    fun abandon() {
        if (!switchedOn) return
        sink("PERF aahotspot abandoned ownAp=true sinceStartMs=${SystemClock.elapsedRealtime() - startedAt}")
        release(null)
    }

    /** Switches our AP off, then waits for Wi-Fi, within one shared [RELEASE_WAIT_MILLIS] deadline. */
    private fun release(done: (() -> Unit)?): Boolean {
        switchedOn = false
        releasing = true
        stopWatch()
        kotlin.concurrent.thread(name = "carlink-aa-hotspot-off") {
            try {
                val began = SystemClock.elapsedRealtime()
                val deadline = began + RELEASE_WAIT_MILLIS
                runCatching { HotspotManager.setHotspotEnabled(app, false) }
                val apOff = waitFor(deadline) { runCatching { CarHotspotStatus.isEnabled(app) }.getOrNull() != true }
                val offMs = SystemClock.elapsedRealtime() - began
                val wifiBack = !wifiWasOn || waitFor(deadline) { runCatching { app.getSystemService(WifiManager::class.java)?.isWifiEnabled }.getOrNull() == true }
                sink("PERF aahotspot released apOff=$apOff offMs=$offMs wifiBack=$wifiBack waitedMs=${SystemClock.elapsedRealtime() - began} station=${station().token()}")
            } finally {
                releasing = false
            }
            done?.invoke()
        }
        return true
    }

    private fun waitFor(end: Long, condition: () -> Boolean): Boolean {
        while (!condition()) {
            if (SystemClock.elapsedRealtime() >= end) return false
            try { Thread.sleep(250) } catch (_: InterruptedException) { return false }
        }
        return true
    }

    /** An Android Auto session starts on [path]: watch the hotspot while it is the car hotspot. */
    fun sessionOn(path: WirelessPath?) {
        if (active && path == WirelessPath.CAR_HOTSPOT) startWatch() else stopWatch()
    }

    /** The session reached its picture on [path]. */
    fun connected(path: WirelessPath) {
        if (!active || path != WirelessPath.CAR_HOTSPOT) return
        val now = SystemClock.elapsedRealtime()
        sink("PERF aahotspot joined path=CAR_HOTSPOT sinceStartMs=${now - startedAt} " +
            "sinceApUpMs=${if (apUpAt > 0) now - apUpAt else -1} station=${station().token()} band=${readBand().token}")
        probe("joined")
    }

    fun stopWatch() {
        if (!watching) return
        watching = false
        main.removeCallbacks(sampler)
        if (!window.isEmpty) sink("PERF aahotspot link ${window.drain()} final=true")
        probe("end")
    }

    private fun startWatch() {
        if (watching) return
        watching = true
        sampleCount = 0
        main.postDelayed(sampler, SAMPLE_MILLIS)
    }

    private val sampler = object : Runnable {
        override fun run() {
            if (!watching) return
            window.add(runCatching { CarHotspotStatus.isEnabled(app) }.getOrNull(), station())
            if (++sampleCount % SAMPLES_PER_LINE == 0) sink("PERF aahotspot link ${window.drain()}")
            main.postDelayed(this, SAMPLE_MILLIS)
        }
    }

    /**
     * Reads `dumpsys wifi` through the already approved local ADB shell and logs the real AP
     * frequency and the station state (`PERF aahotspot adbwifi at=...`). Off the main thread, one
     * at a time, read only; without ADB access it logs the access result and changes nothing.
     * Not in the 5 s link summary: each read is a fresh ADB connection, which is not cheap.
     */
    private fun probe(at: String) {
        if (!probing.compareAndSet(false, true)) return
        kotlin.concurrent.thread(name = "carlink-aa-wifidump-$at") {
            try {
                val r = adbProbe.read()
                val dump = r.dump
                if (dump != null && dump.apBand != ApBandKnown.UNKNOWN) adbBand = dump.apBand
                sink("PERF aahotspot adbwifi at=$at access=${r.access ?: "error"} " + (dump?.token() ?: "unavailable"))
            } finally {
                probing.set(false)
            }
        }
    }

    /** Client Wi-Fi networks (not VPN) and the first one's frequency. Two cheap binder reads. */
    @Suppress("DEPRECATION") // connectionInfo is the API-25-compatible read.
    fun station(): StationState {
        val connectivity = app.getSystemService(ConnectivityManager::class.java)
        val networks = connectivity?.allNetworks.orEmpty().count { network ->
            connectivity!!.getNetworkCapabilities(network)?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            } == true
        }
        val mhz = if (networks > 0) runCatching { app.getSystemService(WifiManager::class.java)?.connectionInfo?.frequency ?: 0 }.getOrDefault(0) else 0
        return StationState(networks, mhz)
    }

    /**
     * The saved AP band, where firmware lets an app read it (`getWifiApConfiguration` below API 30,
     * `getSoftApConfiguration` from 30). Android 10 refuses apps targeting 29+ (SecurityException),
     * which is the usual case: [ApBandKnown.UNKNOWN].
     */
    fun readBand(): ApBandKnown = runCatching {
        val wifi = app.getSystemService(WifiManager::class.java) ?: return@runCatching ApBandKnown.UNKNOWN
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val config = wifi.javaClass.getMethod("getSoftApConfiguration").invoke(wifi)
            ApBandKnown.fromSoftAp(config?.javaClass?.getMethod("getBand")?.invoke(config) as? Int)
        } else {
            val config = wifi.javaClass.getMethod("getWifiApConfiguration").invoke(wifi)
            ApBandKnown.fromLegacy(config?.javaClass?.getField("apBand")?.getInt(config))
        }
    }.getOrDefault(ApBandKnown.UNKNOWN)

    private companion object {
        const val SAMPLE_MILLIS = 1_000L
        /** How long to wait for the AP to go down, and then for Wi-Fi to come back. */
        const val RELEASE_WAIT_MILLIS = 8_000L
        const val SAMPLES_PER_LINE = 5
    }
}
