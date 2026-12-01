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
import com.shilapi.xcertplay.network.CarHotspotStatus
import com.shilapi.xcertplay.network.CarHotspotTethering

/**
 * Experiment `aa-car-hotspot`: on a BYD, wireless Android Auto tries the car's own hotspot before
 * Wi-Fi Direct, so the one radio serves a single 5 GHz network instead of hopping between the home
 * 2.4 GHz network and the Wi-Fi Direct group (docs/perf/OFFICIAL_AA_RECEIVER.md finding 1).
 *
 * Main process only. It decides once per start ([decide]), starts the hotspot through the same
 * code CarPlay uses ([CarHotspotTethering.enable], only with the driver's "Switch the car hotspot
 * on"), and writes `PERF aahotspot` lines (docs/perf/LEDGER.md). It never switches the hotspot off
 * and never touches the station Wi-Fi: DiAuto runs with `auto-enable-hotspot` false on this path,
 * so the access point also stays up across a dropped session.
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
        val band = readBand()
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
        // Only where the experiment could apply: every other start stays silent.
        if (experimentOn && byd && engine == Engine.ANDROID_AUTO && method == ConnectionMethod.AUTOMATIC) {
            sink("PERF aahotspot decision first=${decision.first} why=${decision.why} band=${band.token} " +
                "bandSrc=${if (band == ApBandKnown.UNKNOWN) "unreadable" else "apconfig"} radio5=${radio5 ?: "unknown"} " +
                "apOn=${wifi.carHotspotOn ?: "unknown"} canStart=$canStart station=${station().token()} $expToken")
        }
        return decision.first
    }

    /** Switches the hotspot on (the driver's opt-in is checked by the caller) and reports how it went. */
    fun start(done: (Boolean) -> Unit): Boolean {
        val before = station()
        val began = SystemClock.elapsedRealtime()
        kotlin.concurrent.thread(name = "carlink-aa-hotspot") {
            val result = runCatching {
                CarHotspotTethering.enable(app, isCancelled = { false }, log = { EventLog.add("CarLink", it) })
            }.getOrNull()
            val up = result == CarHotspotTethering.Result.READY
            val now = SystemClock.elapsedRealtime()
            if (up) apUpAt = now
            val after = station()
            sink("PERF aahotspot ap result=${result ?: "ERROR"} upMs=${now - began} sinceStartMs=${now - startedAt} " +
                "stationBefore=${before.token()} stationAfter=${after.token()} band=${readBand().token}")
            // The station can drop a moment after the AP is up: look again once it has settled.
            if (up) main.postDelayed({
                sink("PERF aahotspot ap-settled stationAfter3s=${station().token()} apOn=${CarHotspotStatus.isEnabled(app) ?: "unknown"}")
            }, 3_000)
            done(up)
        }
        return true
    }

    fun fellBack(problems: List<Any>, to: WirelessPath?) {
        sink("PERF aahotspot fallback from=CAR_HOTSPOT to=${to ?: "none"} why=${problems.joinToString("+")} " +
            "sinceStartMs=${SystemClock.elapsedRealtime() - startedAt}")
        // The kill switch: a car whose hotspot cannot be used stops trying it from the next session.
        Perf.experiments?.reportSymptom("aa-car-hotspot", "hotspot unusable ${problems.joinToString("+")}")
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
    }

    fun stopWatch() {
        if (!watching) return
        watching = false
        main.removeCallbacks(sampler)
        if (!window.isEmpty) sink("PERF aahotspot link ${window.drain()} final=true")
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
        const val SAMPLES_PER_LINE = 5
    }
}
