package com.carlink.core.settings

import android.content.Context
import com.shilapi.xcertplay.AirPlayPersistence

/**
 * The settings a driver sets once for both CarPlay and Android Auto. Each value says what the driver wants; `connection/CarPlaySettings` and
 * `connection/aa/AaSessionSettings` translate it into each
 * engine's own storage. [Picture.CUSTOM] and [InterfaceSize.CUSTOM] mean an Advanced, per-engine
 * value was set and the unified choice must not overwrite it.
 */
data class UnifiedSettings(
    val connectionMethod: ConnectionMethod = ConnectionMethod.AUTOMATIC,
    val carHotspot: WifiDetails = WifiDetails(),
    /** The first saved Same Wi-Fi network; the others are [moreWifis] (see [SameWifiNetworks]). */
    val homeWifi: WifiDetails = WifiDetails(),
    val moreWifis: List<WifiDetails> = emptyList(),
    val picture: Picture = Picture.AUTOMATIC,
    val interfaceSize: InterfaceSize = InterfaceSize.MEDIUM,
    val dayNight: DayNight = DayNight.AUTOMATIC,
    /** Minutes after midnight, for [DayNight.SCHEDULE]. */
    val nightStartMinute: Int = 19 * 60,
    val nightEndMinute: Int = 7 * 60,
    val rightHandDrive: Boolean = false,
    val soundThroughCarBluetooth: Boolean = false,
    /** How far CarPlay music and video sound is buffered behind the picture ([AudioDelay]). */
    val audioDelay: AudioDelay = AudioDelay.NORMAL,
    val sendCarLocation: Boolean = true,
    val bydDirections: Boolean = true,
    val showAdvanced: Boolean = false,
    val labUnlocked: Boolean = false,
    /** Lab: write performance measurements to the log ([com.carlink.core.perf.Perf.measure]); from the next start. */
    val performanceLog: Boolean = false,
    /** Learned steering-wheel buttons ([WheelKeys]); applies from the next connection. */
    val wheelKeys: Map<WheelAction, Int> = emptyMap(),
    /** Sound levels in dB against the engines' own ([AudioLevels.PLAYBACK_DB]); from the next connection. */
    val mediaLevelDb: Int = 0,
    val navigationLevelDb: Int = 0,
    val callLevelDb: Int = 0,
    /** CarPlay calls play as media instead of as a phone call (GitHub #32); opt-in, may bring echo. */
    val callAudioAsMedia: Boolean = false,
    /** Press play once a session is back when the phone was playing music as the last one ended. */
    val resumeMusic: Boolean = false,
    /** CarPlay lowers its own music while a navigation prompt plays (GitHub #83). */
    val duckMusicForDirections: Boolean = true,
    /** CarPlay's Same Wi-Fi reaches the network over this screen's wired Ethernet, not its Wi-Fi (GitHub #87). */
    val sameWifiWired: Boolean = false,
    /** Software gain on the microphone sent to the phone ([AudioLevels.MIC_DB]). */
    val micGainDb: Int = 0,
    /**
     * Android Auto's size, percent of its Automatic density, under [InterfaceSize.CUSTOM] while the Advanced
     * DPI stays Automatic (set from the switcher's Custom size). CarPlay's custom size is DiPlay's own width.
     */
    val customSizePercent: Int = 100,
    /** The head unit's Back key goes back inside Android Auto (GitHub #72); off, it opens the session menu. */
    val androidAutoBack: Boolean = true,
    /**
     * BYD: "Share car data": the car's battery (Apple Maps' low-charge warning, Android Auto's charging stops, issue #115)
     * and its wheel speed and gear (CarPlay's dead reckoning, Android Auto's speed, gear and parking-brake sensors), both
     * read through the BYD SDK. Null until the driver chooses: then on exactly where CarLink has seen this DiLink's BYD
     * system answer ([CarDataSharing.defaultOn]).
     */
    val shareCarData: Boolean? = null,
    /** BYD: CarPlay may play an app's video on the car's screen, only while the car reads as in P. */
    val videoWhileParked: Boolean = false,
    /** BYD: the driver said that video may also play outside P, for passengers; the gear is then not read. */
    val videoWhileDriving: Boolean = false,
    /** BYD: the playing song and who is calling on the car's dashboard; null like [shareCarData]. */
    val dashboardCards: Boolean? = null,
    /** BYD: the car's own call screen stays away while a phone's picture is in front, over local ADB; null = off. */
    val hideCarCallScreen: Boolean? = null,
    /** BYD: spoken directions play on the car's own navigation volume, for both engines; null = on there. */
    val directionsOnNaviVolume: Boolean? = null,
    /** BYD: the car's ambient light follows the music of both engines (the car's own music rhythm); off by default. */
    val ambientMusicRhythm: Boolean = false,
    /** The car's model for Android Auto's energy model and pack size ([com.carlink.core.ev.EvCarModel]). */
    val evModel: com.carlink.core.ev.EvCarModel = com.carlink.core.ev.EvCarModel.AUTOMATIC,
    /** The charging inlets both phones are told about. */
    val chargingPlugs: com.carlink.core.ev.EvPlugs = com.carlink.core.ev.EvPlugs.CCS2_TYPE2,
    /** Settings › Display › Safe picture: a plainer picture for a unit that shows a black or green screen ([SafePicture]). */
    val safePicture: SafePicture = SafePicture.OFF,
    /** Clean up the voice on calls and for the assistant (echo cancellation, noise filter): both engines, off by default. */
    val voiceProcessing: Boolean = false,
    /** Who leads when the car's own audio and the phone's both want to play ([AudioFocusMode]). */
    val audioFocus: AudioFocusMode = AudioFocusMode.AUTOMATIC,
    /** Wi-Fi Direct's radio band for both engines ([WifiDirectBand]). */
    val wifiDirectBand: WifiDirectBand = WifiDirectBand.AUTOMATIC,
    /** Stop the car's Wi-Fi searches, and leave its 2.4 GHz Wi-Fi, while a phone is connected (HomeWifiPause): the driver's choice, null = on for a BYD only. */
    val pauseHomeWifi: Boolean? = null,
    /** Keep the car's own bottom bar (a BYD's climate bar) under CarPlay and Android Auto: the driver's choice, null = on for a BYD only. */
    val keepBottomBar: Boolean? = null,
    /** Android Auto sound stays on the phone (DiAuto's media sink off); the third value of the Sound row. */
    val soundOnPhone: Boolean = false,
) {
    /** The car's battery is shared: the driver's choice, else on for a DiLink whose BYD system answers. */
    val shareBattery: Boolean get() = shareCarData ?: CarDataSharing.defaultOn

    /** [directionsOnNaviVolume] in effect on a car with [profile]. */
    fun usesNaviVolume(profile: VehicleProfile): Boolean = profile == VehicleProfile.BYD_DILINK && directionsOnNaviVolume != false

    /** [ambientMusicRhythm] in effect on a car with [profile]. */
    fun usesAmbientRhythm(profile: VehicleProfile): Boolean = profile == VehicleProfile.BYD_DILINK && ambientMusicRhythm

    /** [hideCarCallScreen] in effect on a car with [profile]. */
    fun hidesCarCallScreen(profile: VehicleProfile): Boolean =
        // Off until chosen: it needs local ADB (appops), which the BYD SDK answering says nothing about.
        profile == VehicleProfile.BYD_DILINK && (hideCarCallScreen ?: false)

    /** [dashboardCards] in effect on a car with [profile]. */
    fun showsDashboardCards(profile: VehicleProfile): Boolean =
        profile == VehicleProfile.BYD_DILINK && (dashboardCards ?: CarDataSharing.defaultOn)

    /**
     * Whether [engine]'s running session must start again for what changed since [before]: a phone is told
     * about the car's battery only when it connects. The car model is Android Auto's alone.
     */
    fun needsReconnect(before: UnifiedSettings, engine: com.carlink.core.core.Engine): Boolean =
        shareBattery != before.shareBattery || (shareBattery && (chargingPlugs != before.chargingPlugs ||
            (engine == com.carlink.core.core.Engine.ANDROID_AUTO && evModel != before.evModel))) ||
            // Android Auto sends its calls only to a car that asked when it connected; off takes the cards away at once.
            (engine == com.carlink.core.core.Engine.ANDROID_AUTO && !(before.dashboardCards ?: CarDataSharing.defaultOn) && (dashboardCards ?: CarDataSharing.defaultOn))

    /** [pauseHomeWifi] in effect on a car with [profile]. */
    fun pausesHomeWifi(profile: VehicleProfile): Boolean = pauseHomeWifi ?: (profile == VehicleProfile.BYD_DILINK)

    /**
     * [keepBottomBar] in effect on a car with [profile]; null = nobody chose and the car is not a BYD,
     * so the engines keep their own setting.
     */
    fun keepsBottomBar(profile: VehicleProfile): Boolean? = keepBottomBar ?: true.takeIf { profile == VehicleProfile.BYD_DILINK }

    /** Video plays in any gear: only with the video switch itself on. */
    val videoInAnyGear: Boolean get() = videoWhileParked && videoWhileDriving

    /** The car's wheel speed and gear are shared (the same switch as [shareBattery]). */
    val shareMotion: Boolean get() = shareBattery
}

/** [security] is "OPEN" or "" (unknown); [lastUsed] is when a saved Same Wi-Fi network was last saved. */
data class WifiDetails(val ssid: String = "", val password: String = "", val security: String = "", val lastUsed: Long = 0)

/** [HEADUNIT_SERVER] is Android Auto only; CarPlay treats it as [AUTOMATIC]. */
enum class ConnectionMethod { AUTOMATIC, SAME_WIFI, CAR_HOTSPOT, WIFI_DIRECT, HEADUNIT_SERVER }

/** Quality versus load; [CUSTOM] when Advanced picked exact per-engine values. */
enum class Picture { AUTOMATIC, BEST, BALANCED, LIGHT, CUSTOM }

/** [EXTRA_LARGE] for screens read from further away (GitHub #83); [CUSTOM] when Advanced set exact per-engine values. */
enum class InterfaceSize { SMALL, MEDIUM, LARGE, EXTRA_LARGE, CUSTOM }

enum class DayNight { AUTOMATIC, DAY, NIGHT, SCHEDULE }

/** CarPlay's music buffer: lower keeps sound in step with the picture, higher rides out Wi-Fi gaps. */
enum class AudioDelay { LOW, NORMAL, HIGH }

/**
 * Two steps for a picture that stays black or green (DiPlay #13, #26): [SAFE] asks both engines for the plainest stream
 * (H.264, 30 fps, the picture drawn straight to the screen, the video chip); [SOFTWARE] adds the processor's decoder
 * (Android Auto's FFmpeg; CarPlay's H.264 always uses what Android offers, so it only gets [SAFE]).
 */
enum class SafePicture { OFF, SAFE, SOFTWARE }

/** [PHONE] keeps the phone's audio on top (Android Auto's static focus, CarPlay takes focus); [CAR] lets the car's audio win. */
enum class AudioFocusMode { AUTOMATIC, PHONE, CAR }

/** Wi-Fi Direct's band; [AUTOMATIC] lets Android choose (5 GHz where it can). */
enum class WifiDirectBand { AUTOMATIC, GHZ_5, GHZ_2_4 }

/** Main-process storage for [UnifiedSettings]. */
class UnifiedSettingsStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // The single entry older versions kept loads as the first saved network (migration).
    fun load(): UnifiedSettings {
        val savedWifis = SameWifiNetworks.merge(SameWifiNetworks.decode(prefs.getString("home_wifis", null)),
            WifiDetails(prefs.getString("home_wifi_ssid", "")!!, prefs.getString("home_wifi_password", "")!!))
        return UnifiedSettings(
        connectionMethod = enumOr(prefs.getString("connection_method", null), ConnectionMethod.AUTOMATIC),
        carHotspot = WifiDetails(prefs.getString("car_hotspot_ssid", "")!!, prefs.getString("car_hotspot_password", "")!!),
        homeWifi = savedWifis.firstOrNull() ?: WifiDetails(),
        moreWifis = savedWifis.drop(1),
        // Custom was "an Advanced row set exact values"; those rows are gone, so it reads as Automatic.
        picture = enumOr(prefs.getString("picture", null), Picture.AUTOMATIC).let { if (it == Picture.CUSTOM) Picture.AUTOMATIC else it },
        interfaceSize = enumOr(prefs.getString("interface_size", null), InterfaceSize.MEDIUM),
        dayNight = enumOr(prefs.getString("day_night", null), DayNight.AUTOMATIC),
        nightStartMinute = prefs.getInt("night_start", 19 * 60),
        nightEndMinute = prefs.getInt("night_end", 7 * 60),
        rightHandDrive = driveSide(prefs.getBoolean(KEY_DRIVE_SIDE_CHOSEN, false), prefs.getBoolean("right_hand_drive", false),
            if (prefs.contains(KEY_STEREO_RIGHT)) prefs.getBoolean(KEY_STEREO_RIGHT, false) else null),
        soundThroughCarBluetooth = prefs.getBoolean("sound_car_bluetooth", false),
        // Until saved once, follow the Music buffer an earlier version set in DiPlay (500 ms or 1 s was High).
        audioDelay = enumOr(prefs.getString("audio_delay", null),
            if (AirPlayPersistence.loadMediaBufferMillis(appContext, wireless = true) >= 500) AudioDelay.HIGH else AudioDelay.NORMAL),
        sendCarLocation = prefs.getBoolean("send_location", true),
        bydDirections = prefs.getBoolean("byd_directions", true),
        showAdvanced = prefs.getBoolean("show_advanced", false),
        labUnlocked = prefs.getBoolean("lab_unlocked", false),
        performanceLog = prefs.getBoolean(KEY_PERFORMANCE_LOG, false),
        wheelKeys = WheelKeys.decode(prefs.getString("wheel_keys", null)),
        mediaLevelDb = prefs.getInt("media_level_db", 0),
        navigationLevelDb = prefs.getInt("navigation_level_db", 0),
        callLevelDb = prefs.getInt("call_level_db", 0),
        callAudioAsMedia = prefs.getBoolean("call_audio_as_media", false),
        resumeMusic = prefs.getBoolean("resume_music", false),
        duckMusicForDirections = prefs.getBoolean("duck_music_directions", true),
        sameWifiWired = prefs.getBoolean("same_wifi_wired", false),
        micGainDb = prefs.getInt("mic_gain_db", 0),
        customSizePercent = prefs.getInt("custom_size_percent", 100),
        androidAutoBack = prefs.getBoolean("android_auto_back", true),
        // Older versions kept two switches: on if either was on. Both off was the default, not a choice.
        shareCarData = when {
            prefs.contains("share_car_data") -> prefs.getBoolean("share_car_data", false)
            prefs.getBoolean("share_battery", false) || prefs.getBoolean("share_motion", false) -> true
            else -> null
        }.also { CarDataSharing.defaultOn = prefs.getBoolean(CarDataSharing.KEY_CAR_DATA_READY, false) },
        videoWhileParked = prefs.getBoolean("video_while_parked", false),
        videoWhileDriving = prefs.getBoolean("video_while_driving", false),
        dashboardCards = if (prefs.contains("dashboard_cards")) prefs.getBoolean("dashboard_cards", false) else null,
        directionsOnNaviVolume = if (prefs.contains("directions_navi_volume")) prefs.getBoolean("directions_navi_volume", true) else null,
        ambientMusicRhythm = prefs.getBoolean("ambient_music_rhythm", false),
        hideCarCallScreen = if (prefs.contains("hide_car_call_screen")) prefs.getBoolean("hide_car_call_screen", false) else null,
        evModel = com.carlink.core.ev.EvCarModel.fromName(prefs.getString("ev_model", null)),
        chargingPlugs = com.carlink.core.ev.EvPlugs.fromName(prefs.getString("charging_plugs", null)),
        safePicture = enumOr(prefs.getString("safe_picture", null), SafePicture.OFF),
        voiceProcessing = prefs.getBoolean("voice_processing", false),
        audioFocus = enumOr(prefs.getString("audio_focus", null), AudioFocusMode.AUTOMATIC),
        wifiDirectBand = enumOr(prefs.getString("wifi_direct_band", null), WifiDirectBand.AUTOMATIC),
        pauseHomeWifi = if (prefs.contains("pause_home_wifi")) prefs.getBoolean("pause_home_wifi", false) else null,
        keepBottomBar = if (prefs.contains("keep_bottom_bar")) prefs.getBoolean("keep_bottom_bar", true) else null,
        soundOnPhone = prefs.getBoolean("sound_on_phone", false),
    )
    }

    fun save(settings: UnifiedSettings) {
        // The driving side counts as chosen once the driver changes it from what CarLink showed.
        val sideChosen = prefs.getBoolean(KEY_DRIVE_SIDE_CHOSEN, false) || settings.rightHandDrive != load().rightHandDrive
        prefs.edit()
            .putBoolean(KEY_DRIVE_SIDE_CHOSEN, sideChosen)
            .putString("connection_method", settings.connectionMethod.name)
            .putString("car_hotspot_ssid", settings.carHotspot.ssid)
            .putString("car_hotspot_password", settings.carHotspot.password)
            .putString("home_wifi_ssid", settings.homeWifi.ssid)
            .putString("home_wifi_password", settings.homeWifi.password)
            .putString("home_wifis", SameWifiNetworks.encode(SameWifiNetworks.all(settings)))
            .putString("picture", settings.picture.name)
            .putString("interface_size", settings.interfaceSize.name)
            .putString("day_night", settings.dayNight.name)
            .putInt("night_start", settings.nightStartMinute)
            .putInt("night_end", settings.nightEndMinute)
            // Unchosen, the stored side stays as it was: writing the stereo's default would make it look chosen.
            .apply { if (sideChosen) putBoolean("right_hand_drive", settings.rightHandDrive) }
            .putBoolean("sound_car_bluetooth", settings.soundThroughCarBluetooth)
            .putString("audio_delay", settings.audioDelay.name)
            .putBoolean("send_location", settings.sendCarLocation)
            .putBoolean("byd_directions", settings.bydDirections)
            .putBoolean("show_advanced", settings.showAdvanced)
            .putBoolean("lab_unlocked", settings.labUnlocked)
            .putBoolean(KEY_PERFORMANCE_LOG, settings.performanceLog)
            .putString("wheel_keys", WheelKeys.encode(settings.wheelKeys))
            .putInt("media_level_db", settings.mediaLevelDb)
            .putInt("navigation_level_db", settings.navigationLevelDb)
            .putInt("call_level_db", settings.callLevelDb)
            .putBoolean("call_audio_as_media", settings.callAudioAsMedia)
            .putBoolean("resume_music", settings.resumeMusic)
            .putBoolean("duck_music_directions", settings.duckMusicForDirections)
            .putBoolean("same_wifi_wired", settings.sameWifiWired)
            .putInt("mic_gain_db", settings.micGainDb)
            .putInt("custom_size_percent", settings.customSizePercent)
            .putBoolean("android_auto_back", settings.androidAutoBack)
            .remove("share_battery").remove("share_motion")
            .apply { settings.shareCarData?.let { putBoolean("share_car_data", it) } ?: remove("share_car_data") }
            .putBoolean("video_while_parked", settings.videoWhileParked)
            .putBoolean("video_while_driving", settings.videoWhileDriving)
            .apply { settings.directionsOnNaviVolume?.let { putBoolean("directions_navi_volume", it) } ?: remove("directions_navi_volume") }
            .apply { settings.hideCarCallScreen?.let { putBoolean("hide_car_call_screen", it) } ?: remove("hide_car_call_screen") }
            .putBoolean("ambient_music_rhythm", settings.ambientMusicRhythm)
            .apply { settings.dashboardCards?.let { putBoolean("dashboard_cards", it) } ?: remove("dashboard_cards") }
            .putString("ev_model", settings.evModel.name)
            .putString("charging_plugs", settings.chargingPlugs.name)
            .putString("safe_picture", settings.safePicture.name)
            .putBoolean("voice_processing", settings.voiceProcessing)
            .putString("audio_focus", settings.audioFocus.name)
            .putString("wifi_direct_band", settings.wifiDirectBand.name)
            .apply { settings.pauseHomeWifi?.let { putBoolean("pause_home_wifi", it) } ?: remove("pause_home_wifi") }
            .apply { settings.keepBottomBar?.let { putBoolean("keep_bottom_bar", it) } ?: remove("keep_bottom_bar") }
            .putBoolean("sound_on_phone", settings.soundOnPhone)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    /** The driver side an FYT/Joying stereo reported (HeadUnitSignals); the default until the driver chooses. */
    fun saveStereoDriveSide(right: Boolean) {
        prefs.edit().putBoolean(KEY_STEREO_RIGHT, right).apply()
    }

    companion object {
        private const val PREFS = "carlink_unified"
        private const val KEY_PERFORMANCE_LOG = "performance_log"

        /** Only [UnifiedSettings.performanceLog], for either process's start, before the store is built. */
        fun performanceLog(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PERFORMANCE_LOG, false)

        private const val KEY_DRIVE_SIDE_CHOSEN = "drive_side_chosen"
        private const val KEY_STEREO_RIGHT = "stereo_right_hand_drive"

        /**
         * Right-hand drive: the driver's choice once made, or a stored right (before the marker existed,
         * right could only be the driver's choice), else the stereo's driver side, else left.
         */
        fun driveSide(chosen: Boolean, storedRight: Boolean, stereoRight: Boolean?): Boolean =
            if (chosen || storedRight) storedRight else stereoRight ?: false
    }
}
