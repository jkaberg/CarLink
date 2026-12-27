package com.carlink.core.connection

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.carlink.core.core.Engine
import com.carlink.core.settings.WifiEnvironmentReader
import com.carlink.core.settings.UnifiedSettings
import com.carlink.core.settings.UnifiedSettingsStore
import com.carlink.core.settings.WifiEnvironment
import com.carlink.core.settings.WirelessPath
import com.carlink.core.settings.isValid
import com.carlink.core.connection.aa.AaSessionSettings
import com.carlink.core.perf.Perf
import java.util.concurrent.Executors

/**
 * CarLink's single [SessionManager] with the real engines (main process). Everything that starts,
 * stops or watches a session goes through [get].
 */
object Connection {
    private const val TAG = "CarLink-Connection"

    @Volatile private var instance: SessionManager? = null

    fun get(context: Context): SessionManager = instance ?: synchronized(this) {
        instance ?: create(context.applicationContext).also {
            instance = it
            watchRadios(context.applicationContext, it)
        }
    }

    /**
     * Location, Bluetooth or Wi-Fi switched on from anywhere (quick settings included): a start
     * blocked on it checks again at once. Only returning through Home's own fix button did, so a
     * driver who turned Location on from the panel stayed blocked (Galaxy Tab, 2026-10-27).
     */
    private fun watchRadios(app: Context, sessions: SessionManager) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: android.content.Intent) {
                // Wi-Fi's state is a sticky broadcast: registering replays the current one, which is not a change.
                if (isInitialStickyBroadcast) return
                // Android Auto's kept Wi-Fi Direct group (grace after Disconnect) goes with its radios and phone.
                when (intent.action) {
                    android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED ->
                        if (intent.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, -1) == android.bluetooth.BluetoothAdapter.STATE_TURNING_OFF)
                            sessions.releaseKeptGroup("Bluetooth off")
                    android.net.wifi.WifiManager.WIFI_STATE_CHANGED_ACTION ->
                        when (intent.getIntExtra(android.net.wifi.WifiManager.EXTRA_WIFI_STATE, -1)) {
                            android.net.wifi.WifiManager.WIFI_STATE_DISABLING, android.net.wifi.WifiManager.WIFI_STATE_DISABLED -> {
                                sessions.releaseKeptGroup("Wi-Fi off")
                                // A wireless session waits for Wi-Fi instead of failing (stereos turn it off at ACC off, #167).
                                sessions.onWifiOff()
                            }
                            // A session held for Wi-Fi starts again; any other blocked start checks again at once.
                            android.net.wifi.WifiManager.WIFI_STATE_ENABLED -> sessions.onWifiOn()
                        }
                    android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED ->
                        androidx.core.content.IntentCompat.getParcelableExtra(intent, android.bluetooth.BluetoothDevice.EXTRA_DEVICE, android.bluetooth.BluetoothDevice::class.java)
                            ?.address?.let { sessions.releaseKeptGroup("phone Bluetooth disconnected", it) }
                }
                val turnedOn = when (intent.action) {
                    android.location.LocationManager.MODE_CHANGED_ACTION ->
                        app.getSystemService(android.location.LocationManager::class.java)
                            ?.let(androidx.core.location.LocationManagerCompat::isLocationEnabled) == true
                    android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED ->
                        intent.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, -1) == android.bluetooth.BluetoothAdapter.STATE_ON
                    else -> false
                }
                if (turnedOn) sessions.onSettingsChanged()
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(android.location.LocationManager.MODE_CHANGED_ACTION)
            addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(android.net.wifi.WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        androidx.core.content.ContextCompat.registerReceiver(app, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        // The Microphone/Camera switch changes the app-op of this package; shortcut: not verified on a device, Home's resume re-checks too.
        runCatching {
            val ops = app.getSystemService(android.app.AppOpsManager::class.java)
            val listener = android.app.AppOpsManager.OnOpChangedListener { _, _ ->
                android.os.Handler(android.os.Looper.getMainLooper()).post { sessions.onPrivacyMayHaveChanged() }
            }
            listOf(android.app.AppOpsManager.OPSTR_RECORD_AUDIO, android.app.AppOpsManager.OPSTR_CAMERA)
                .forEach { ops?.startWatchingMode(it, app.packageName, listener) }
        }
    }

    /**
     * Starts Android Auto's ":aa" process ahead of time (reading one setting starts the process
     * but not the engine), so a phone plugged in later does not wait for a cold process start:
     * 4.5 s from plug-in to the engine on the tablet (2026-10-09). Cheap when it already runs.
     * Skipped on a memory-tight unit that knows no Android phone ([EnginePrewarmPolicy]).
     */
    fun prewarm(context: Context) {
        val app = context.applicationContext
        // App start and Home's resume both ask within milliseconds of each other on a cold start.
        if (!prewarming.compareAndSet(false, true)) return
        Thread({
            try {
                val known = runCatching { com.carlink.core.detect.KnownPhones(app).all().values }.getOrDefault(emptyList())
                if (!EnginePrewarmPolicy.shouldPrewarm(DeviceCapabilities.signals(app), known)) {
                    logPrewarmSkipped()
                    return@Thread
                }
                val started = android.os.SystemClock.uptimeMillis()
                runCatching { com.carlink.core.engine.AndroidAutoSettings.read(app, listOf("wifi-connection-mode")) }
                    .onFailure { com.carlink.core.diagnostics.EventLog.add("CarLink", "Android Auto engine warm-up failed: ${it.javaClass.simpleName}: ${it.message}") }
                val took = android.os.SystemClock.uptimeMillis() - started
                if (took > 300) com.carlink.core.diagnostics.EventLog.add("CarLink", "Android Auto engine process warmed in $took ms")
            } finally {
                prewarming.set(false)
            }
        }, "carlink-prewarm").start()
    }

    private val prewarming = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * [prewarm] at the first trigger (ACC on, Home shown, a known phone's Bluetooth, a USB attach)
     * instead of after the start-up delay, but only once the main thread has nothing else queued,
     * so it never delays a frame. The work itself runs on its own thread; repeated calls are no-ops.
     */
    fun prewarmWhenIdle(context: Context) {
        val app = context.applicationContext
        if (prewarming.get()) return
        val post = {
            Looper.myQueue().addIdleHandler { prewarm(app); false }
            Unit
        }
        if (Looper.myLooper() === Looper.getMainLooper()) post() else Handler(Looper.getMainLooper()).post { post() }
    }
    private val prewarmSkipLogged = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun logPrewarmSkipped() {
        if (prewarmSkipLogged.compareAndSet(false, true)) {
            com.carlink.core.diagnostics.EventLog.add("CarLink",
                "Android Auto engine not prewarmed: no Android phone known (it starts when one connects)")
        }
    }

    /** Home is in front: start the last-used phone wirelessly when the rules allow (see [SessionManager.onHomeShown]). */
    @android.annotation.SuppressLint("MissingPermission") // The name is read only when the permission allows.
    fun onHomeShown(context: Context) {
        val app = context.applicationContext
        prewarmWhenIdle(app)
        homeShown(app)
        get(app).onPrivacyMayHaveChanged() // the driver comes back from Quick settings
        wheelKeyService?.check("home")
    }

    /** Set with the session layer; brings a BYD's wheel-button service back. */
    @Volatile private var wheelKeyService: WheelKeyServiceWatch? = null

    /** A known phone's Bluetooth connected: Home is in front, or [quiet] when it is not ([SessionManager.onBluetoothPhone]). */
    fun onBluetoothPhone(context: Context, address: String, kind: com.carlink.core.core.PhoneKind, name: String?, quiet: Boolean = false) {
        val app = context.applicationContext
        prewarmWhenIdle(app)
        get(app).onBluetoothPhone(address, kind, name, quiet)
    }

    /** Connects [phone]. False: it can only use a cable and none is plugged in; the caller tells the driver. */
    fun choosePhone(context: Context, phone: com.carlink.core.detect.PairedPhone): Boolean {
        val engine = phone.kind.engine
        if (!phone.cableOnly || engine == null) get(context).connect(phone.address, phone.kind, phone.name)
        else if (DeviceEnvironment.usbPhonePresent(context, engine)) get(context).connect(null, phone.kind, phone.name, com.carlink.core.core.Transport.USB)
        else return false
        return true
    }

    private fun homeShown(app: Context) {
        get(app).onHomeShown(DeviceEnvironment.startablePhones(app), DeviceEnvironment.lastPhoneAddress(app))
    }

    private fun create(app: Context): SessionManager {
        val unified = UnifiedSettingsStore(app)
        val adapters = mapOf(
            Engine.CARPLAY to CarPlayAdapter(app),
            Engine.ANDROID_AUTO to AndroidAutoAdapter(app),
        )
        val environment = DeviceEnvironment(app) { request, path ->
            // The car hotspot as the session will use it: typed, or read from the system (writeSession's effectiveSettings).
            val stored = unified.load()
            val settings = if (path == WirelessPath.CAR_HOTSPOT) effectiveSettings(stored, WifiEnvironmentReader.read(app, stored)) else stored
            enginePreflight(app, settings, request, path)
        }
        com.carlink.core.detect.PairingLoss.watch(app)
        val manager = SessionManager(
            adapters = adapters,
            environment = environment,
            applySettings = { plan -> applySession(app, plan) },
            worker = Executors.newSingleThreadExecutor { Thread(it, "carlink-session") },
            main = Handler(Looper.getMainLooper()),
            profiles = ConnectionProfiles.sharedPreferences(app),
            startPerfSession = { Perf.experiments?.startSession { Perf.facts(app) } },
        )
        HomeWifiPause.install(app, manager) {
            unified.load().let { it.wifiDirectBand != com.carlink.core.settings.WifiDirectBand.GHZ_2_4 && it.pausesHomeWifi }
        }
        wheelKeyService = WheelKeyServiceWatch.install(app, manager.state)
        // A stereo sleeping at ignition off ends a CarPlay re-dial (cp-reconnect-long); runtime-only broadcast.
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(app, object : android.content.BroadcastReceiver() {
                override fun onReceive(context: Context, intent: android.content.Intent) {
                    MusicLink(app).driveEnded()
                    manager.onScreenOff()
                }
            }, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        return manager
    }

    /** Settings with the car's own hotspot filled in where the firmware lets CarLink read it. */
    fun effectiveSettings(settings: UnifiedSettings, wifi: WifiEnvironment): UnifiedSettings =
        com.carlink.core.settings.SameWifiNetworks.forJoined(settings, wifi.joinedSsid).let {
            if (!it.carHotspot.isValid() && wifi.systemHotspot != null) it.copy(carHotspot = wifi.systemHotspot) else it
        }

    /** Writes the session's settings into its engine (worker thread; IPC to ":aa" for Android Auto). */
    private fun applySession(app: Context, plan: SessionPlan) {
        val started = android.os.SystemClock.uptimeMillis()
        try {
            writeSession(app, plan)
        } catch (e: Exception) {
            // The engine keeps whatever the last successful write gave it, which may be another arm.
            com.carlink.core.diagnostics.EventLog.add(Perf.TAG,
                "exp settings write failed (${e.javaClass.simpleName}); :aa runs with the previous experiment set")
            throw e
        } finally {
            com.carlink.core.diagnostics.EventLog.add("CarLink",
                "${plan.engine} settings written in ${android.os.SystemClock.uptimeMillis() - started} ms")
        }
    }

    private fun writeSession(app: Context, plan: SessionPlan) {
        // The removed Advanced rows' old values (once per install; already done at app start in the main process).
        com.carlink.core.settings.SettingsMigration.runMain(app)
        if (plan.engine == Engine.ANDROID_AUTO) com.carlink.core.settings.SettingsMigration.runAndroidAuto(app)
        val stored = UnifiedSettingsStore(app).load()
        val wifi = WifiEnvironmentReader.read(app, stored)
        val settings = effectiveSettings(stored, wifi)
        DashboardCards.apply(app, settings)
        // Every start, so the HEVC fallback knows whether this attempt sends HEVC (presets: never).
        val automatic = automaticPicture(app, settings, plan)
        val picture = CarPlayHevcMemory(app).apply(automatic?.first ?: PicturePolicy.ENGINE_DEFAULTS)
        // The adaptive loop (docs/perf/ADAPTIVE.md): this session's rung and audio buffer, judged when it ends.
        com.carlink.core.learn.Adaptive.begin(app, plan.engine, automatic?.second,
            targetFps = if (plan.engine == Engine.CARPLAY) picture.carPlayFps else picture.aaFps,
            transport = plan.transport.name.lowercase(), path = plan.path?.name?.lowercase() ?: "", safe = settings.safePicture.name.lowercase())
        val audioAuto = if (settings.audioDelay == com.carlink.core.settings.AudioDelay.NORMAL)
            com.carlink.core.learn.Adaptive.audioState(app, plan.engine) else null
        // The session's performance experiments (docs/perf/): decided once per connection request in
        // SessionManager.start (every attempt of it reuses the set), handed to the engine with its
        // other settings.
        val perf = Perf.experiments?.current
        when (plan.engine) {
            Engine.CARPLAY -> {
                val fineLocation = app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                CarPlaySettingsPolicy.apply(app, CarPlaySettingsPolicy.map(settings, plan.path, fineLocation,
                    brandName = CarLinkCore.config.accessoryName, picture = picture, 
                    audioStep = audioAuto?.index ?: 0,
                    bydHeadUnit = com.carlink.core.detect.HeadUnitDetector.isDiLink(app),
                    decoder = presetDecoder(app, settings)))
            }
            Engine.ANDROID_AUTO -> {
                val values = AaSessionSettings.values(settings, plan.transport, plan.path,
                    carName = CarLinkCore.config.accessoryName, panelDensityDpi = app.resources.displayMetrics.densityDpi, wifi = wifi,
                    picture = picture,
                    bydHeadUnit = com.carlink.core.detect.HeadUnitDetector.isDiLink(app),
                    bydDiLink5 = android.os.Build.MODEL == "DiLink5.1",
                    perf = perf, audioAuto = audioAuto,
                    compressedMusic = plan.transport != com.carlink.core.core.Transport.WIRELESS || MusicLink(app).compressed(),
                    savedScreenMode = runCatching {
                        com.carlink.core.engine.AndroidAutoSettings.read(app, listOf(AaSessionSettings.SCREEN_MODE_KEY))
                            .getInt(AaSessionSettings.SCREEN_MODE_KEY, AaSessionSettings.SCREEN_FULL)
                    }.getOrDefault(AaSessionSettings.SCREEN_FULL))
                values.problem?.let { Log.w(TAG, "Android Auto settings: $it") }
                AaSessionSettings.apply(app, values)
            }
        }
    }

    /** This device's decoders for a Picture preset, which is cut to what they carry ([PicturePolicy.fitCarPlay], #126). */
    private fun presetDecoder(app: Context, settings: UnifiedSettings): DeviceCapabilities? = when (settings.picture) {
        com.carlink.core.settings.Picture.BEST, com.carlink.core.settings.Picture.BALANCED, com.carlink.core.settings.Picture.LIGHT ->
            runCatching { DeviceCapabilities.read(app) }.getOrNull()
        else -> null
    }

    /** Automatic picture from this device's decoders ([PicturePolicy]); probed once, on the session worker. */
    private fun automaticPicture(app: Context, settings: UnifiedSettings, plan: SessionPlan): Pair<PictureChoice, com.carlink.core.learn.Adaptive.Applied>? {
        if (settings.picture != com.carlink.core.settings.Picture.AUTOMATIC) return null
        var choice = runCatching { PicturePolicy.choose(DeviceCapabilities.read(app)) }.getOrDefault(PicturePolicy.ENGINE_DEFAULTS)
        com.carlink.core.diagnostics.EventLog.add("CarLink", "Automatic picture: ${choice.summary}")
        // A known stereo's overrides, only under Automatic: a driver's Picture choice is never overridden.
        StereoQuirks.current()?.let { quirk ->
            choice = quirk.apply(choice)
            com.carlink.core.diagnostics.EventLog.add("CarLink", "Stereo quirk profile ${quirk.id}: ${quirk.describe()} (${quirk.evidence})")
        }
        // The rung this car, phone and path earned (never above the ceiling just chosen); no rung changes mid-session.
        val applied = com.carlink.core.learn.Adaptive.applyPicture(app, plan.engine, plan, choice)
        return applied.choice to applied
    }

    /** Each engine's own checks, in [Problem] terms. */
    private fun enginePreflight(app: Context, settings: UnifiedSettings, request: SessionRequest, path: WirelessPath?): List<Problem> {
        if (request.engine != Engine.CARPLAY) return emptyList()
        val plan = SessionPlan(request.engine, request.transport, path, request.phoneAddress, request.phoneName, request.usbAttach)
        return CarPlayPreflight.check(app, plan, settings).map { problem ->
            when (problem) {
                CarPlayProblem.AuthenticationMissing -> Problem.CARPLAY_AUTH_MISSING
                CarPlayProblem.VpnConsentNeeded -> Problem.VPN_CONSENT
                is CarPlayProblem.PermissionsMissing -> Problem.PERMISSIONS
                CarPlayProblem.BluetoothOff -> Problem.BLUETOOTH_OFF
                CarPlayProblem.NoIphoneSelected -> Problem.NO_IPHONE_SELECTED
                is CarPlayProblem.IphoneNotBonded -> Problem.PHONE_NOT_PAIRED
                CarPlayProblem.WifiOff -> Problem.WIFI_OFF
                is CarPlayProblem.SameWifiNameUnreadable ->
                    if (problem.needsLocationOn) Problem.LOCATION_OFF
                    else if (problem.needsLocationPermission) Problem.PERMISSIONS else Problem.SAME_WIFI_NOT_JOINED
                CarPlayProblem.SameWifiDetailsMissing -> Problem.SAME_WIFI_DETAILS
                CarPlayProblem.SameWifiNotConnected, CarPlayProblem.SameWifiMultipleNetworks,
                is CarPlayProblem.SameWifiDifferentNetwork -> Problem.SAME_WIFI_NOT_JOINED
                CarPlayProblem.CarHotspotDetailsMissing -> Problem.CAR_HOTSPOT_DETAILS
                CarPlayProblem.CarHotspotOff -> Problem.CAR_HOTSPOT_OFF
            }
        }
    }
}
