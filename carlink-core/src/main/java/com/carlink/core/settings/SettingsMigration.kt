package com.carlink.core.settings

import android.content.Context
import android.util.Log
import com.carlink.core.diagnostics.EventLog
import com.carlink.core.engine.AndroidAutoSettings
import com.carlink.core.perf.Perf
import com.carlink.core.perf.PerfOverride
import com.shilapi.xcertplay.AirPlayPersistence
import com.shilapi.xcertplay.CarPlayDock

/**
 * Carries what drivers set in the Advanced rows that were removed (fewer settings, 2026-12) over to the setting or
 * rule that decides it now. Merged controls take the old values over (a switch is on if either old one was on), and
 * a value that was only an engine default is not read as a choice.
 *
 * Runs once per install: the main process's part at app start ([runMain], off the main thread; a session start waits
 * for it), the Android Auto part at the first Android Auto session ([runAndroidAuto], in the worker that already
 * talks to ":aa", so no extra process start). Never per session, never per screen. A backup made before the removal
 * goes through [fromLegacy] as well ([SettingsMigration.REMOVED_IDS]).
 */
object SettingsMigration {
    /** The Advanced row ids that no longer exist; an old backup may still carry them. */
    val REMOVED_IDS = setOf(
        "cp_scale", "cp_fps", "cp_width", "cp_dock", "cp_hevc", "cp_direct_output", "cp_hevc_sw", "cp_smooth", "cp_focus",
        "cp_buffered_music", "cp_echo", "cp_voice", "aa_resolution", "aa_fps", "aa_codec", "aa_sw_decode", "aa_view_mode",
        "aa_sw_decoder", "aa_sink", "aa_static_focus", "aa_playback_focus", "aa_audio_buffer", "aa_audio_queue", "aa_mic_aec",
        "aa_mic_ns", "aa_mic_agc", "aa_aac", "aa_p2p_24", "aa_quick_reconnect", "aa_low_latency",
    )

    /** What the old values mean now; null leaves the new setting alone. */
    data class Changes(
        val safePicture: SafePicture? = null,
        val voiceProcessing: Boolean? = null,
        val audioFocus: AudioFocusMode? = null,
        val wifiDirectBand: WifiDirectBand? = null,
        val audioDelay: AudioDelay? = null,
        val soundOnPhone: Boolean? = null,
        /** Experiment key to the forced state (only ON: an old default is not a choice). */
        val experiments: Set<String> = emptySet(),
    )

    private fun on(old: Map<String, String>, id: String) = old[id] == "true"

    /**
     * [old] holds the old rows' values by id, as the Advanced rows encoded them ("true"/"false", or the option value),
     * only for the ones that exist. Pure.
     *
     * Not carried over, because CarLink's automatic picture wrote them every session and a stored value is rarely a
     * choice: cp_hevc, cp_direct_output, aa_codec, aa_view_mode, aa_resolution, aa_fps, cp_scale, cp_fps (Safe picture and
     * the device's decoder decide now), and cp_width, cp_dock, aa_aac (Interface size, the driving side and the AAC
     * experiment decide).
     */
    fun changesFrom(old: Map<String, String>): Changes {
        val experiments = buildSet {
            if (on(old, "cp_smooth")) add(Perf.CP_SMOOTH_VIDEO)
            if (on(old, "cp_buffered_music")) add(Perf.CP_BUFFERED_MUSIC)
            if (on(old, "aa_low_latency")) add(Perf.AA_LOW_LATENCY_DECODER)
            if (on(old, "aa_quick_reconnect")) add(Perf.AA_QUICK_RECONNECT)
        }
        val focus = when {
            on(old, "cp_focus") || on(old, "aa_static_focus") || old["aa_playback_focus"] == "1" -> AudioFocusMode.PHONE
            old["aa_playback_focus"] == "2" -> AudioFocusMode.CAR
            else -> null
        }
        val band = when {
            on(old, "aa_p2p_24") || old["cp_p2p_channel"] == "-2" -> WifiDirectBand.GHZ_2_4
            old["cp_p2p_channel"] == "-5" -> WifiDirectBand.GHZ_5
            else -> null
        }
        val buffer = old["aa_audio_buffer"]?.toIntOrNull()
        val queue = old["aa_audio_queue"]?.toIntOrNull()
        val delay = when {
            (buffer != null && buffer < 8) || (queue != null && queue in 1..49) -> AudioDelay.LOW
            queue == 0 -> AudioDelay.HIGH
            else -> null
        }
        return Changes(
            safePicture = SafePicture.SOFTWARE.takeIf { on(old, "aa_sw_decode") },
            voiceProcessing = true.takeIf { listOf("cp_echo", "cp_voice", "aa_mic_aec", "aa_mic_ns", "aa_mic_agc").any { on(old, it) } },
            audioFocus = focus,
            wifiDirectBand = band,
            audioDelay = delay,
            soundOnPhone = true.takeIf { old["aa_sink"] == "false" },
            experiments = experiments,
        )
    }

    /** [settings] with [changes] merged in: a new setting that already moved off its default keeps its value. */
    fun merge(settings: UnifiedSettings, changes: Changes): UnifiedSettings = settings.copy(
        safePicture = changes.safePicture?.takeIf { it > settings.safePicture } ?: settings.safePicture,
        voiceProcessing = settings.voiceProcessing || changes.voiceProcessing == true,
        audioFocus = changes.audioFocus?.takeIf { settings.audioFocus == AudioFocusMode.AUTOMATIC } ?: settings.audioFocus,
        wifiDirectBand = changes.wifiDirectBand?.takeIf { settings.wifiDirectBand == WifiDirectBand.AUTOMATIC } ?: settings.wifiDirectBand,
        audioDelay = changes.audioDelay?.takeIf { settings.audioDelay == AudioDelay.NORMAL } ?: settings.audioDelay,
        soundOnPhone = settings.soundOnPhone || changes.soundOnPhone == true,
    )

    /** Saves [changes] (unified settings and forced experiments). */
    fun apply(context: Context, changes: Changes) {
        val store = UnifiedSettingsStore(context)
        val before = store.load()
        val after = merge(before, changes)
        if (after != before) store.save(after)
        changes.experiments.forEach { runCatching { Perf.experiments?.setOverride(it, PerfOverride.ON) } }
        EventLog.add("CarLink", "settings migrated: $changes")
    }

    /** A backup from before the removal: its [REMOVED_IDS] values go through the same mapping. */
    fun fromLegacy(context: Context, old: Map<String, String>) {
        val changes = changesFrom(old)
        if (changes != Changes()) apply(context, changes)
    }

    private const val PREFS = "carlink_migrations"
    private const val MAIN_DONE = "fewer_settings_main"
    private const val AA_DONE = "fewer_settings_aa"
    @Volatile private var mainDone = false

    /**
     * The main process's values: CarPlay's preferences (one SharedPreferences file, already cached) and CarLink's own.
     * Call off the main thread at app start, after [Perf.install]; a second call, or a call after it finished, costs one
     * flag read.
     */
    @Synchronized fun runMain(context: Context) {
        if (mainDone) return
        val app = context.applicationContext
        val flags = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (flags.getBoolean(MAIN_DONE, false)) { mainDone = true; return }
        runCatching {
            val started = android.os.SystemClock.uptimeMillis()
            val dip = app.getSharedPreferences("xcertplay_airplay", Context.MODE_PRIVATE)
            val old = buildMap {
                if (dip.contains("smooth_video")) put("cp_smooth", dip.getBoolean("smooth_video", false).toString())
                if (dip.contains("main_buffered_audio")) put("cp_buffered_music", dip.getBoolean("main_buffered_audio", false).toString())
                put("cp_focus", AirPlayPersistence.loadAudioFocusEnabled(app).toString())
                put("cp_echo", AirPlayPersistence.loadCallEchoCancellation(app).toString())
                put("cp_voice", AirPlayPersistence.loadCallVoiceFilter(app).toString())
                put("cp_p2p_channel", AirPlayPersistence.loadWifiP2pPreferredChannel(app).toString())
            }
            fromLegacy(app, old)
            // Dock position follows the driving side now; a stored choice would stay with no row to undo it.
            if (CarPlayDock.load(app) != CarPlayDock.AUTOMATIC) CarPlayDock.save(app, CarPlayDock.AUTOMATIC)
            // Two start switches became one: on if either was on.
            CarLinkPreferences(app).let { p ->
                val start = p.autoConnectUsb || p.autoConnectBluetooth
                if (p.autoConnectUsb != start) p.autoConnectUsb = start
                if (p.autoConnectBluetooth != start) p.autoConnectBluetooth = start
                // Three Bluetooth switches became one chooser: "wireless through the module" off meant this screen's own.
                if (!p.wirelessOnExternalBluetooth) {
                    p.useAndroidBluetooth = true
                    p.useStereoBluetooth = false
                    p.wirelessOnExternalBluetooth = true
                }
            }
            flags.edit().putBoolean(MAIN_DONE, true).apply()
            mainDone = true
            Log.i("CarLink", "settings migration (main) took ${android.os.SystemClock.uptimeMillis() - started} ms")
        }.onFailure { Log.w("CarLink", "settings migration (main) failed: $it") }
    }

    /**
     * Android Auto's old values, read from ":aa" once (a blocking call: the session worker only). Marked done even if
     * ":aa" had nothing, so it never repeats.
     */
    @Synchronized fun runAndroidAuto(context: Context) {
        val app = context.applicationContext
        val flags = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (flags.getBoolean(AA_DONE, false)) return
        runCatching {
            val bundle = AndroidAutoSettings.read(app, AA_KEYS.values.toList())
            val old = buildMap {
                AA_KEYS.forEach { (id, key) -> if (bundle.containsKey(key)) put(id, bundle.get(key).toString()) }
            }
            fromLegacy(app, old)
            flags.edit().putBoolean(AA_DONE, true).apply()
        }.onFailure { Log.w("CarLink", "settings migration (Android Auto) failed: $it") }
    }

    /** Old row id to DiAuto's preference key. */
    private val AA_KEYS = mapOf(
        "aa_sw_decode" to "force-software-decoding", "aa_sink" to "enable-audio-sink", "aa_static_focus" to "static-audio-focus",
        "aa_playback_focus" to "playback-focus-mode", "aa_audio_buffer" to "audio-latency-multiplier",
        "aa_audio_queue" to "audio-queue-capacity", "aa_mic_aec" to "mic-echo-canceler", "aa_mic_ns" to "mic-noise-suppressor",
        "aa_mic_agc" to "mic-auto-gain-control", "aa_p2p_24" to "debug-force-p2p-band-24", "aa_low_latency" to "debug-video-low-latency",
        "aa_quick_reconnect" to com.andrerinas.openheadunit.connection.QuickReconnectPolicy.HOST_KEY,
    )
}
