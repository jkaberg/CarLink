package com.carlink.core.settings

import android.content.Context
import android.os.Bundle
import com.carlink.core.core.Engine
import com.carlink.core.engine.AndroidAutoSettings
import com.shilapi.xcertplay.AirPlayPersistence
import com.shilapi.xcertplay.UsbChargingCurrent

/** Where an Advanced or Lab setting appears (the same categories as the Essentials). */
enum class SettingsCategory { CONNECTION, DISPLAY, SOUND, NAVIGATION, CAR, GENERAL }

/** Advanced: shown with "Show advanced". Lab: experimental or debug, unlocked from About. */
enum class Tier { ADVANCED, LAB }

/** When a change takes effect, shown on the row so nothing surprises the driver. */
enum class Applies { NOW, NEXT_CONNECTION }

/** Which unified Essential an Advanced value overrides; editing it marks that Essential CUSTOM ([BOTTOM_BAR]: sets it to match). */
enum class Overrides { PICTURE, INTERFACE_SIZE, BOTTOM_BAR }

data class SettingOption(val value: String, val label: String)

sealed class Control {
    class Toggle(val read: (EngineAccess) -> Boolean, val write: (EngineAccess, Boolean) -> Unit) : Control()
    class Choice(
        val options: List<SettingOption>,
        val read: (EngineAccess) -> String,
        val write: (EngineAccess, String) -> Unit,
    ) : Control()
}

/** One engine-specific setting, edited natively in CarLink (design/REBUILD_PLAN.md "Advanced"). */
data class AdvancedSetting(
    val id: String,
    val engine: Engine,
    val category: SettingsCategory,
    val tier: Tier,
    val title: String,
    val description: String,
    val applies: Applies,
    val control: Control,
    val overrides: Overrides? = null,
)

/**
 * Reads and writes engine values. CarPlay settings belong to the main process, so they go
 * through DiPlay's own typed persistence. Android Auto settings belong to ":aa": they are read
 * once into [androidAuto] (call [loadAndroidAuto] off the main thread) and written through the
 * settings bridge.
 */
class EngineAccess(val context: Context) {
    @Volatile var androidAuto: Bundle = Bundle()
        private set

    fun loadAndroidAuto() {
        androidAuto = AndroidAutoSettings.read(context)
    }

    fun aaInt(key: String, default: Int): Int = if (androidAuto.containsKey(key)) androidAuto.getInt(key, default) else default
    fun aaBool(key: String, default: Boolean): Boolean =
        if (androidAuto.containsKey(key)) androidAuto.getBoolean(key, default) else default
    fun aaString(key: String, default: String): String = androidAuto.getString(key) ?: default

    fun putAa(key: String, value: Any) {
        val bundle = Bundle()
        when (value) {
            is Int -> bundle.putInt(key, value)
            is Boolean -> bundle.putBoolean(key, value)
            is String -> bundle.putString(key, value)
        }
        androidAuto = Bundle(androidAuto).apply { putAll(bundle) }
        AndroidAutoSettings.write(context, bundle)
    }
}

private fun options(vararg pairs: Pair<Any, String>) = pairs.map { SettingOption(it.first.toString(), it.second) }

private fun carPlayToggle(read: (Context) -> Boolean, write: (Context, Boolean) -> Unit) =
    Control.Toggle({ read(it.context) }, { access, value -> write(access.context, value) })

private fun carPlayIntChoice(options: List<SettingOption>, read: (Context) -> Int, write: (Context, Int) -> Unit) =
    Control.Choice(options, { read(it.context).toString() }, { access, value -> write(access.context, value.toInt()) })

private fun aaToggle(key: String, default: Boolean) =
    Control.Toggle({ it.aaBool(key, default) }, { access, value -> access.putAa(key, value) })

private fun aaIntChoice(key: String, default: Int, options: List<SettingOption>) =
    Control.Choice(options, { it.aaInt(key, default).toString() }, { access, value -> access.putAa(key, value.toInt()) })

/** Android audio stream choices DiPlay accepts (0 = by usage, otherwise a legacy stream type). */
private val audioStreams = options(0 to "Automatic", 3 to "Media", 4 to "Alarm", 5 to "Notification", 1 to "System", 10 to "Accessibility")

/**
 * The curated engine settings (from the full inventories of both engines). Unsafe or
 * firmware-specific options (cluster geometry, ADB-only vehicle data, identity) stay out. The one
 * exception is the battery: Settings › Car › Share car data (BYD, issue #115) is a
 * first-class CarLink setting that drives DiPlay's `battery_to_iphone` and Android Auto's EV routing.
 * Rows that a CarLink setting or an automatic rule decides were removed; [SettingsMigration] carries their old values over.
 */
object AdvancedSettings {
    val all: List<AdvancedSetting> = listOf(
        AdvancedSetting("cp_hide_top", Engine.CARPLAY, SettingsCategory.DISPLAY, Tier.ADVANCED,
            "Hide the status bar", "Use the whole screen for CarPlay.", Applies.NOW,
            carPlayToggle(AirPlayPersistence::loadHideTopBar, AirPlayPersistence::saveHideTopBar)),
        AdvancedSetting("cp_hide_bottom", Engine.CARPLAY, SettingsCategory.DISPLAY, Tier.ADVANCED,
            "Hide the navigation bar", "Use the whole screen for CarPlay.", Applies.NOW,
            carPlayToggle(AirPlayPersistence::loadHideBottomBar, AirPlayPersistence::saveHideBottomBar)),
        AdvancedSetting("cp_adapt_pip", Engine.CARPLAY, SettingsCategory.DISPLAY, Tier.ADVANCED,
            "Re-negotiate size in split screen", "Off scales the picture; on asks the iPhone for the new size.",
            Applies.NOW, carPlayToggle(AirPlayPersistence::loadAdaptPipResolution, AirPlayPersistence::saveAdaptPipResolution)),

        // ---------- CarPlay: sound ----------
        AdvancedSetting("cp_media_stream", Engine.CARPLAY, SettingsCategory.SOUND, Tier.ADVANCED,
            "Media audio stream", "Change this if CarPlay music plays too quietly or on the wrong channel.",
            Applies.NEXT_CONNECTION, carPlayIntChoice(audioStreams, AirPlayPersistence::loadMediaAudioChannel, AirPlayPersistence::saveMediaAudioChannel)),
        AdvancedSetting("cp_nav_stream", Engine.CARPLAY, SettingsCategory.SOUND, Tier.ADVANCED,
            "Navigation audio stream", "Channel used for CarPlay directions.",
            Applies.NEXT_CONNECTION, carPlayIntChoice(audioStreams, AirPlayPersistence::loadNavigationAudioChannel,
                AirPlayPersistence::saveNavigationAudioChannel)),
        AdvancedSetting("cp_yield", Engine.CARPLAY, SettingsCategory.SOUND, Tier.ADVANCED,
            "Mute music for car announcements", "Briefly silence CarPlay when the car plays a chime or message.",
            Applies.NEXT_CONNECTION, carPlayToggle(AirPlayPersistence::loadAudioFocusAutoYield, AirPlayPersistence::saveAudioFocusAutoYield)),
        // #83, DiPlay #148: on by default (CarPlaySettingsPolicy.apply); off is the way back if directions go silent.
        AdvancedSetting("cp_clear_prompts", Engine.CARPLAY, SettingsCategory.SOUND, Tier.ADVANCED,
            "Clear navigation voice over USB", "Asks the iPhone for directions and Siri's replies above phone quality (8 kHz). Turn it off if directions go silent.",
            Applies.NEXT_CONNECTION, carPlayToggle(AirPlayPersistence::loadSpeechWithout8And16Khz, AirPlayPersistence::saveSpeechWithout8And16Khz)),

        // ZLink's is_cp_mic_force_8k and SpeedPlay's 8/16 kHz recorder (re-headunit-apps zlink.md, speedplay.md):
        // some stereos' microphones and echo cancellers work only at call rates. DiPlay's own opt-in, USB only.
        AdvancedSetting("cp_call_rate", Engine.CARPLAY, SettingsCategory.SOUND, Tier.LAB,
            "Calls at phone-call rate", "Over USB, calls and their microphone use 8 to 32 kHz audio, as stock CarPlay stereos do, instead of 48 kHz. Try it if the other person hears you choppy or robotic; turn it off if a call has no sound.",
            Applies.NEXT_CONNECTION, carPlayToggle(AirPlayPersistence::loadCallAtCallRate, AirPlayPersistence::saveCallAtCallRate)),

        // ---------- CarPlay: connection, car, lab ----------
        // Wi-Fi Direct's band is one CarLink setting (UnifiedSettings.wifiDirectBand, both engines); a channel pinned here wins over it.
        AdvancedSetting("cp_p2p_channel", Engine.CARPLAY, SettingsCategory.CONNECTION, Tier.LAB,
            "Wi-Fi Direct channel", "Pin CarPlay's Wi-Fi Direct link to one channel if it drops. Automatic follows the Wi-Fi Direct band in Settings › Connection.",
            Applies.NEXT_CONNECTION, Control.Choice(options(0 to "Follow the band", 36 to "Channel 36", 149 to "Channel 149",
                1 to "Channel 1", 6 to "Channel 6", 11 to "Channel 11"),
                { access -> AirPlayPersistence.loadWifiP2pPreferredChannel(access.context).let { if (it > 0) it else 0 }.toString() },
                { access, value -> AirPlayPersistence.saveWifiP2pPreferredChannel(access.context, value.toInt()) })),
        // Upstream DiPlay #514 / CarLink #11: a weak USB port drops the iPhone ("could not queue USBMUX read").
        AdvancedSetting("cp_usb_charging", Engine.CARPLAY, SettingsCategory.CONNECTION, Tier.ADVANCED,
            "iPhone charging over USB", "Offer the iPhone less charging current if wired CarPlay drops after a few seconds.",
            Applies.NEXT_CONNECTION, Control.Choice(
                options(UsbChargingCurrent.NORMAL.key to "Normal", UsbChargingCurrent.REDUCED.key to "Reduced (1.5 A)",
                    UsbChargingCurrent.LOW.key to "Low (0.5 A)"),
                { AirPlayPersistence.loadUsbChargingCurrent(it.context).key },
                { access, value -> AirPlayPersistence.saveUsbChargingCurrent(access.context, UsbChargingCurrent.fromKey(value)) })),
        AdvancedSetting("cp_fingers", Engine.CARPLAY, SettingsCategory.CAR, Tier.ADVANCED,
            "Gesture for the session menu", "Swipe down with this many fingers on CarPlay to open its menu.",
            Applies.NOW, carPlayIntChoice(options(2 to "Two fingers", 3 to "Three fingers", 4 to "Four fingers"),
                AirPlayPersistence::loadSettingsGestureFingers) { c, v ->
                c.getSharedPreferences("xcertplay_airplay", Context.MODE_PRIVATE).edit().putInt("settings_gesture_fingers", v).apply()
            }),
        AdvancedSetting("cp_debug", Engine.CARPLAY, SettingsCategory.GENERAL, Tier.LAB,
            "CarPlay debug logs", "Record detailed CarPlay logs for troubleshooting.",
            Applies.NEXT_CONNECTION, carPlayToggle(AirPlayPersistence::loadDebugLogsEnabled, AirPlayPersistence::saveDebugLogsEnabled)),
        AdvancedSetting("aa_dpi", Engine.ANDROID_AUTO, SettingsCategory.DISPLAY, Tier.ADVANCED,
            "Pixel density (DPI)",
            "Higher DPI makes Android Auto's controls bigger. On a wide screen, 100 gives the widescreen layout (media beside the map).",
            // 100: open-headunit #1101, DPI 103 or lower switches Android Auto to its wide layout on ultrawide screens.
            Applies.NEXT_CONNECTION, aaIntChoice("dpi-pixel-density", 0, options(0 to "Automatic", 100 to "100 (widescreen layout)",
                120 to "120", 160 to "160",
                200 to "200", 240 to "240", 280 to "280", 320 to "320")), Overrides.INTERFACE_SIZE),
        AdvancedSetting("aa_screen_mode", Engine.ANDROID_AUTO, SettingsCategory.DISPLAY, Tier.ADVANCED,
            "Full screen", "How Android Auto uses the screen around the car's bars.",
            Applies.NOW, aaIntChoice("fullscreen-mode", 1, options(1 to "Full screen", 3 to "Full screen, avoid the notch",
                2 to "Keep the bottom bar", 0 to "Keep both bars")), Overrides.BOTTOM_BAR),
        AdvancedSetting("aa_stretch", Engine.ANDROID_AUTO, SettingsCategory.DISPLAY, Tier.ADVANCED,
            "Stretch to fill", "Fill the screen even if the picture's shape differs.",
            Applies.NEXT_CONNECTION, aaToggle("stretch_to_fill", true)),
        AdvancedSetting("aa_newest_picture", Engine.ANDROID_AUTO, SettingsCategory.DISPLAY, Tier.ADVANCED,
            "Skip to the newest picture",
            "When pictures pile up, show the latest one for less delay. Turn this off if movement looks less smooth.",
            Applies.NEXT_CONNECTION, aaToggle("newest-picture", true)),
        AdvancedSetting("aa_separate", Engine.ANDROID_AUTO, SettingsCategory.SOUND, Tier.ADVANCED,
            "Separate audio streams", "Use different car channels for music, directions and the assistant.",
            Applies.NEXT_CONNECTION, aaToggle("separate-audio-streams", false)),
        // Music, directions and Assistant volume are CarLink's Sound levels (UnifiedSettings), written each session.
        AdvancedSetting("aa_mic_source", Engine.ANDROID_AUTO, SettingsCategory.SOUND, Tier.ADVANCED,
            "Microphone", "Which microphone Android Auto listens with.",
            Applies.NOW, aaIntChoice("mic-input-source", 0, options(0 to "Automatic", 1 to "Raw microphone", 2 to "Voice recognition",
                3 to "Voice communication", 4 to "Bluetooth headset"))),

        // ---------- Android Auto: car, connection, lab ----------
        AdvancedSetting("aa_rotary", Engine.ANDROID_AUTO, SettingsCategory.CAR, Tier.ADVANCED,
            "Rotary controller", "Tell Android Auto the car has a knob or touchpad.",
            Applies.NEXT_CONNECTION, aaToggle("enable-rotary", false)),
        AdvancedSetting("aa_media_keys", Engine.ANDROID_AUTO, SettingsCategory.CAR, Tier.ADVANCED,
            "Send media buttons to Android Auto", "Whether steering-wheel media keys control Android Auto.",
            Applies.NOW, aaIntChoice("media-key-routing", 0, options(0 to "Always", 1 to "Unless Bluetooth audio is on", 2 to "Never"))),
        AdvancedSetting("aa_version_exchange", Engine.ANDROID_AUTO, SettingsCategory.CONNECTION, Tier.LAB,
            "Modern wireless handshake", "Newer handshake some phones expect.",
            Applies.NEXT_CONNECTION, aaToggle("native-wifi-version-exchange", false)),
        AdvancedSetting("aa_fps_counter", Engine.ANDROID_AUTO, SettingsCategory.GENERAL, Tier.LAB,
            "Show frame counter", "Overlay the Android Auto frame rate.", Applies.NOW, aaToggle("show-fps-counter", false)),
    )

    fun forCategory(category: SettingsCategory, showAdvanced: Boolean, lab: Boolean): List<AdvancedSetting> =
        all.filter { it.category == category && ((it.tier == Tier.ADVANCED && showAdvanced) || (it.tier == Tier.LAB && lab)) }
}
