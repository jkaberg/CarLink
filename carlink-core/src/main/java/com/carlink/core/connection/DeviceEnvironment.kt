package com.carlink.core.connection

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.util.Log
import com.carlink.core.core.Engine
import com.carlink.core.core.PhoneKind
import com.carlink.core.detect.HeadUnitDetector
import com.carlink.core.detect.KnownPhones
import com.carlink.core.detect.PhoneClassifier
import com.carlink.core.diagnostics.EventLog
import com.carlink.core.entry.UsbRouterActivity
import com.carlink.core.connection.aa.AaCarHotspotTrial
import com.carlink.core.perf.Perf
import com.carlink.core.settings.CarLinkPreferences
import com.carlink.core.settings.isValid
import com.carlink.core.settings.ConnectionMethod
import com.carlink.core.settings.WifiEnvironmentReader
import com.carlink.core.settings.UnifiedSettingsStore
import com.carlink.core.settings.WirelessPath

/**
 * [SessionManager.Environment] on a real device. [enginePreflight] adds each engine's own checks
 * (CarPlay authentication, VPN consent for USB CarPlay) to [DevicePreflight].
 */
class DeviceEnvironment(
    context: Context,
    private val enginePreflight: (SessionRequest, WirelessPath?) -> List<Problem> = { _, _ -> emptyList() },
) : SessionManager.Environment {
    private val app = context.applicationContext
    private val preferences = CarLinkPreferences(app)
    private val unified = UnifiedSettingsStore(app)
    private val knownPhones = KnownPhones(app)
    private val paths = PathMemory(app)
    private val callMicrophone = CallMicrophoneWatch(app)

    override val autoConnectUsb get() = preferences.autoConnectUsb
    override val autoConnectBluetooth get() = preferences.autoConnectBluetooth
    override var autoConnectPaused: Boolean
        get() = preferences.autoConnectPaused
        set(value) { preferences.autoConnectPaused = value }

    override fun watchNetworks(changed: () -> Unit): () -> Unit = NetworkArrival.watch(app, changed)

    override fun needsWifiClient(request: SessionRequest, path: WirelessPath?): Boolean =
        DevicePreflight.needsWifiClient(request, path, unified.load().sameWifiWired)

    override fun preflight(request: SessionRequest, path: WirelessPath?): List<Problem> {
        val settings = unified.load()
        val wifi = WifiEnvironmentReader.read(app, settings)
        val facts = DevicePreflight.facts(app, request.phoneAddress)
        val engine = enginePreflight(request, path)
        // A USB phone Android would block silently (Microphone/Camera access off) is named before any Allow dialog.
        val privacy = UsbSensorPrivacy.problems(app, request)
        return (DevicePreflight.check(request, path, facts, settings, wifi) + engine + privacy).distinct()
    }

    override fun wirelessPaths(request: SessionRequest): List<WirelessPath> {
        val settings = unified.load()
        val wifi = WifiEnvironmentReader.read(app, settings)
        return WirelessPolicy.candidates(WirelessPolicy.Inputs(
            engine = request.engine,
            settings = settings,
            wifi = wifi,
            headUnit = HeadUnitDetector.looksLikeCarDisplay(app),
            lastWorking = request.phoneAddress?.let { paths.lastWorking(request.engine, it) },
            wifiDirect = WifiDirectSupport.supported(app),
            carHotspotFirst = carHotspotFirst(request, settings, wifi),
        ))
    }

    // Experiment aa-car-hotspot (docs/perf/OFFICIAL_AA_RECEIVER.md finding 1): decided once per
    // start, for Android Auto only. Everything else keeps today's order.
    private val hotspotTrial by lazy { AaCarHotspotTrial(app) }

    private fun carHotspotFirst(request: SessionRequest, settings: com.carlink.core.settings.UnifiedSettings,
                                wifi: com.carlink.core.settings.WifiEnvironment): Boolean {
        val byd = request.engine == Engine.ANDROID_AUTO
        val session = Perf.experiments?.current
        val on = byd && session?.isOn(AA_CAR_HOTSPOT) == true
        return hotspotTrial.decide(
            experimentOn = on, byd = byd, engine = request.engine, method = settings.connectionMethod,
            credentialsKnown = (settings.carHotspot.isValid() && settings.carHotspot.password.isNotEmpty()) ||
                (wifi.systemHotspot != null && wifi.carHotspotOn == true),
            wifi = wifi, autoStart = preferences.autoCarHotspot,
            expToken = session?.token() ?: "exp=none",
        )
    }

    override fun carHotspotIsTrial(request: SessionRequest) = request.engine == Engine.ANDROID_AUTO && hotspotTrial.active

    override fun leaveTrialHotspot(why: String, next: WirelessPath?, done: () -> Unit) = hotspotTrial.leave(why, next, done)

    override fun turnOnCarHotspotForTrial(done: (Boolean) -> Unit): Boolean {
        if (!preferences.autoCarHotspot) return false
        return hotspotTrial.start(done)
    }

    override fun abandonTrialHotspot() = hotspotTrial.abandon()

    override fun pathStarting(request: SessionRequest, path: WirelessPath?) {
        if (request.engine == Engine.ANDROID_AUTO) hotspotTrial.sessionOn(path) else hotspotTrial.stopWatch()
    }

    override fun carPlayPictureNeverCame() {
        CarPlayHevcMemory(app).onNoPicture()
    }

    override fun carPlayPictureCame() {
        CarPlayHevcMemory(app).onPicture()
    }

    override fun rememberWorkingPath(engine: Engine, phoneAddress: String, path: WirelessPath) {
        // The experiment's hotspot success is not "what worked last time": remembering it would put the
        // hotspot first, without the trial's fall-back, in control, killed and normal-build sessions.
        if (com.carlink.core.connection.aa.AaCarHotspotPolicy.remembersPath(engine, path, hotspotTrial.active)) {
            paths.remember(engine, phoneAddress, path)
        }
        if (path == WirelessPath.WIFI_DIRECT) {
            WifiDirectSupport.connected(app)
            WifiDirectCrashGuard.connected(app) // from here it can prove that this firmware copes
        }
        if (engine == Engine.ANDROID_AUTO) hotspotTrial.connected(path)
        // It connected wirelessly, so its pairing works again.
        com.carlink.core.detect.PairingLoss.clear(app, phoneAddress)
    }

    override fun rememberPhone(phoneAddress: String, kind: PhoneKind?, name: String?) {
        kind?.let { knownPhones.remember(phoneAddress, it) }
        knownPhones.rememberName(phoneAddress, name)
        val recent = (listOf(com.carlink.core.detect.KnownPhones.normalize(phoneAddress)) + recentPhones(app)).distinct().take(RECENT_PHONES)
        lastPhone(app).edit().putString(KEY_LAST_PHONE, phoneAddress).putString(KEY_RECENT_PHONES, recent.joinToString(",")).apply()
    }

    override fun phoneLabel(phoneAddress: String, name: String?): String? = knownPhones.label(phoneAddress, name)

    override fun usbSerial(attach: android.content.Intent?): String? = runCatching {
        val device = if (android.os.Build.VERSION.SDK_INT >= 33)
            attach?.getParcelableExtra(UsbManager.EXTRA_DEVICE, android.hardware.usb.UsbDevice::class.java)
        else @Suppress("DEPRECATION") attach?.getParcelableExtra<android.hardware.usb.UsbDevice>(UsbManager.EXTRA_DEVICE)
        device?.serialNumber?.takeIf { it.isNotBlank() }
    }.getOrNull() // SecurityException without permission: unknown

    override fun connectedPhones(): List<PhoneOption> = knownPhones.all()
        .filterKeys { BluetoothWarmup.linked(app, it) }
        .map { (address, kind) -> PhoneOption(address, knownPhones.nameOf(address), kind, present = true) }

    override fun startablePhones(): List<PhoneOption> = startablePhones(app)

    override fun usbPhonePresent(engine: Engine): Boolean = usbPhonePresent(app, engine)

    // A marker the next start checks: did the system die under this attempt? Another path ends a Wi-Fi Direct one.
    override fun onStarting(path: WirelessPath?) = WifiDirectCrashGuard.starting(app, path)

    /**
     * DiAuto's key and media receivers abort ordered key broadcasts; they are declared disabled
     * and enabled only while Android Auto is engaged, so CarPlay keeps the steering-wheel keys.
     */
    override fun onEngaged(engine: Engine?) {
        if (engine == null) WifiDirectCrashGuard.ended(app)
        callMicrophone.setWatching(engine != null)
        if (engine != Engine.ANDROID_AUTO) hotspotTrial.stopWatch()
        if (preferences.rootMode) kotlin.concurrent.thread(name = "carlink-root") { com.carlink.core.settings.RootMode.projecting(engine != null) }
        val state = if (engine == Engine.ANDROID_AUTO) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        ANDROID_AUTO_KEY_RECEIVERS.forEach { name ->
            val component = ComponentName(app, name)
            runCatching {
                if (app.packageManager.getComponentEnabledSetting(component) != state) {
                    app.packageManager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
                }
            }.onFailure { Log.w(TAG, "could not set $name", it) }
        }
    }

    override fun warmUp(request: SessionRequest, done: () -> Unit): Boolean {
        return request.phoneAddress?.let { BluetoothWarmup.start(app, it, done) } ?: false
    }

    // DiPlay's start: Android's own tethering call (needs "Modify system settings"), else the
    // head unit's shell through the local ADB the driver approved; never prompts.
    override fun turnOnCarHotspot(done: (Boolean) -> Unit): Boolean {
        if (!preferences.autoCarHotspot) return false
        if (!com.shilapi.xcertplay.network.CarHotspotTethering.permitted(app)) {
            EventLog.add("CarLink", "car hotspot: \"Modify system settings\" is not allowed")
            return false
        }
        kotlin.concurrent.thread(name = "carlink-hotspot") {
            val result = runCatching {
                com.shilapi.xcertplay.network.CarHotspotTethering.enable(app, isCancelled = { false }, log = { EventLog.add("CarLink", it) })
            }.getOrNull()
            done(result == com.shilapi.xcertplay.network.CarHotspotTethering.Result.READY)
        }
        return true
    }

    override fun returnHome() = CarLinkCore.config.host.openHome(app, CarLinkHost.OpenReason.UNPLUGGED)

    override fun screenOn(): Boolean = app.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false

    override fun log(message: String) = EventLog.add("CarLink", message)

    companion object {
        private const val TAG = "CarLink-Session"
        /** The experiment's key (`Perf.EXPERIMENTS`). */
        const val AA_CAR_HOTSPOT = com.carlink.core.perf.Perf.AA_CAR_HOTSPOT
        private const val KEY_LAST_PHONE = "address"
        private fun lastPhone(context: Context) = context.getSharedPreferences("carlink_last_phone", Context.MODE_PRIVATE)

        /** The phone the driver last connected or asked for; Home's main button offers it first. */
        fun lastPhoneAddress(context: Context): String? = lastPhone(context).getString(KEY_LAST_PHONE, null)

        /** Phones used here, most recent first. */
        private fun recentPhones(context: Context): List<String> =
            lastPhone(context).getString(KEY_RECENT_PHONES, null).orEmpty().split(",").filter { it.isNotBlank() }

        /** A phone of [engine] is on the cable (any process). */
        fun usbPhonePresent(context: Context, engine: Engine): Boolean =
            context.applicationContext.getSystemService(UsbManager::class.java)?.deviceList?.values.orEmpty().any { device ->
                runCatching { PhoneClassifier.classifyUsb(UsbRouterActivity.describe(device)).engine == engine }.getOrDefault(false)
            }

        private const val KEY_RECENT_PHONES = "recent"
        private const val RECENT_PHONES = 6

        /**
         * Every phone CarLink knows, most recently used first, with whether its Bluetooth is connected
         * now (PhoneChoice, PhoneSearch). A phone no longer paired with Android
         * cannot start: it failed "not paired" on every Home (issue #18), so only paired phones there.
         */
        @android.annotation.SuppressLint("MissingPermission") // The names are read only when the permission allows.
        fun startablePhones(context: Context): List<PhoneOption> {
            val app = context.applicationContext
            val known = com.carlink.core.detect.KnownPhones(app)
            val bonded = runCatching {
                app.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.bondedDevices
                    ?.associate { com.carlink.core.detect.KnownPhones.normalize(it.address) to it.name }
            }.getOrNull().orEmpty()
            val recent = recentPhones(app)
            return known.all().filterKeys { it in bonded }.map { (address, kind) ->
                PhoneOption(address, known.label(address, bonded[address]) ?: known.nameOf(address), kind,
                    present = address in bonded && BluetoothWarmup.linked(app, address))
            }.sortedBy { o -> recent.indexOf(o.address).let { if (it < 0) Int.MAX_VALUE else it } }
        }

        val ANDROID_AUTO_KEY_RECEIVERS = listOf(
            "com.andrerinas.openheadunit.connection.CarKeyReceiver",
            "com.andrerinas.openheadunit.app.RemoteControlReceiver",
            "androidx.media.session.MediaButtonReceiver",
        )
    }
}
