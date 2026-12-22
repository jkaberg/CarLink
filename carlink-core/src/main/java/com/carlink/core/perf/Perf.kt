package com.carlink.core.perf

import android.content.Context
import android.content.SharedPreferences
import com.carlink.core.diagnostics.EventLog

/**
 * The main process's performance registry: the experiments (`PerfExperiments`) with their state
 * in SharedPreferences, and the device facts for the Diagnostics export. Experiments are decided
 * here and handed to the engines per session; `:aa` reads its decisions from the session settings,
 * never from this store (each process caches its own prefs).
 *
 * Add an experiment to [EXPERIMENTS] with a row in docs/perf/LEDGER.md.
 */
object Perf {
    // Experiment keys, one const per experiment (DiAuto reads them from `HostIntegration.experiments`).
    const val AA_AAC_MEDIA_AUDIO = "aa-aac-media-audio"
    const val AA_ACK_AFTER_DECODE = "aa-ack-after-decode"
    const val AA_ACK_BUDGET = "aa-ack-budget"
    const val AA_CAR_HOTSPOT = "aa-car-hotspot"
    const val AA_GAL_1_7 = "aa-gal-1-7"
    /** Asks the decoder for its low-latency mode (DiAuto `debug-video-low-latency`). */
    const val AA_LOW_LATENCY_DECODER = "aa-low-latency-decoder"
    const val AA_PING_FAILFAST = "aa-ping-failfast"
    /** After a Wi-Fi drop the phone is offered the network again over its open Bluetooth link (BYD does the same). */
    const val AA_QUICK_RECONNECT = "aa-quick-reconnect"
    const val AA_READER_URGENT_AUDIO = "aa-reader-urgent-audio"
    const val AA_SOCKET_BUFFER_64K = "aa-socket-buffer-64k"
    const val AA_VIDEO_CONFIG_BYD = "aa-video-config-byd"
    const val AA_WIFI_LOW_LATENCY = "aa-wifi-low-latency"
    const val CP_AUDIO_LATENCY = "cp-audio-latency"
    /** CarPlay asks the iPhone to send music ahead (DiPlay `main_buffered_audio`). */
    const val CP_BUFFERED_MUSIC = "cp-buffered-music"
    const val CP_KEEPALIVE = "cp-keepalive"
    /** Wireless CarPlay keeps re-dialling the iPhone for 5 minutes after a drop it did not cause. */
    const val CP_RECONNECT_LONG = "cp-reconnect-long"
    const val CP_SCREEN_SOCKET = "cp-screen-socket"
    /** An iPhone that left the car's Wi-Fi is judged weak-signal or driver-left from the link evidence. */
    const val CP_SIGNAL_AWARE_DROP = "cp-signal-aware-drop"
    /** CarPlay paces video frames by their timestamps (DiPlay `smooth_video`). */
    const val CP_SMOOTH_VIDEO = "cp-smooth-video"
    const val CP_VIDEO_FLUSH = "cp-video-flush"
    const val CP_VIDEO_OUTPUT_THREAD = "cp-video-output-thread"
    /** The Wi-Fi Direct group stays up for the drive and retries re-dial over Bluetooth only. */
    const val P2P_KEEP_GROUP = "p2p-keep-group"
    // In key order.

    /**
     * Every experiment CarLink knows (docs/perf/LEDGER.md has a row for each). What BYD's own receivers do is
     * on by default (docs/perf/OFFICIAL_*_RECEIVER.md); CarLink's own ideas stay off until measured.
     */
    val EXPERIMENTS: List<PerfExperiment> = listOf(
        PerfExperiment(AA_AAC_MEDIA_AUDIO, "Android Auto, wireless: media audio as AAC-LC 48 kHz stereo instead of PCM (BYD's offer)", defaultOn = true),
        PerfExperiment(AA_ACK_AFTER_DECODE,
            "Android Auto: ack each video frame when the decoder releases it (window 16) and show every decoded frame; a keyframe is still requested after a real drop",
            killThreshold = 3, defaultOn = true),
        PerfExperiment(AA_ACK_BUDGET, "Android Auto: hold back acks so frames in flight x decode time stay near 250 ms (only has an effect with aa-ack-after-decode on)", defaultOn = true),
        // Gated to a BYD, Android Auto and automatic wireless by `AaCarHotspotPolicy` (it needs the
        // driver's chosen vehicle, which the device facts do not carry); here it only needs a Wi-Fi AP.
        PerfExperiment(
            key = AA_CAR_HOTSPOT,
            summary = "Android Auto tries the car's own hotspot before Wi-Fi Direct (BYD)",
        ),
        PerfExperiment(AA_GAL_1_7, "Android Auto: ask the phone for protocol 1.7 instead of 1.2 (exact turns, lanes and destination for the HUD); a refusal falls back to 1.2", defaultOn = true),
        // BYD's receiver renders with a bare decoder format and measured no change from the decoder's low-latency key
        // (docs/perf/OFFICIAL_AA_RECEIVER.md), so it stays off; it was a Lab switch (aa_low_latency) before.
        PerfExperiment(AA_LOW_LATENCY_DECODER, "Android Auto: ask the video decoder for its low-latency mode"),
        PerfExperiment(AA_PING_FAILFAST, "Android Auto, wireless: end the session when the phone answers no head unit ping for 3 s (BYD's teardown)", defaultOn = true),
        // BYD's receiver offers the phone the network again over the open Bluetooth link after a drop (aa-proxy-rs's
        // quick_reconnect); it was a Lab switch (aa_quick_reconnect) that BYD's behaviour made the default. Wireless only.
        PerfExperiment(AA_QUICK_RECONNECT,
            "Android Auto, wireless: after a Wi-Fi drop, offer the network again over the phone's open Bluetooth link (BYD's reconnect)", defaultOn = true),
        PerfExperiment(AA_READER_URGENT_AUDIO, "Android Auto: socket reader thread at URGENT_AUDIO (-19) instead of -16", defaultOn = true),
        PerfExperiment(AA_SOCKET_BUFFER_64K, "Android Auto: 64 KB socket receive buffer (BYD's) instead of 256 KB", defaultOn = true),
        PerfExperiment(AA_VIDEO_CONFIG_BYD, "Android Auto: video configuration with real_density and decoder_additional_depth = 1 (BYD's offer)", defaultOn = true),
        PerfExperiment(AA_WIFI_LOW_LATENCY, "Android Auto: Wi-Fi lock WIFI_MODE_FULL_LOW_LATENCY while projecting",
            gate = { if (it.sdk < 29) "API ${it.sdk} < 29" else null }, defaultOn = true),
        PerfExperiment(CP_AUDIO_LATENCY,
            "CarPlay: tell the iPhone the output's real delay (derived from the device's audio buffer) instead of 0", defaultOn = true),
        // Nothing in docs/perf/OFFICIAL_CARPLAY_RECEIVER.md says BYD's receiver asks for buffered main audio (its audio set
        // is the narrower one, §8), so it stays off, as DiPlay ships it; it was an Advanced switch (cp_buffered_music).
        PerfExperiment(CP_BUFFERED_MUSIC, "CarPlay: let the iPhone send music ahead for steadier playback (buffered main audio)"),
        PerfExperiment(CP_KEEPALIVE,
            "CarPlay: advertise the low-power UDP keepalive (keepAliveLowPower, stats as body) so the iPhone sends beacons; TCP liveness stays the backstop", defaultOn = true),
        PerfExperiment(CP_RECONNECT_LONG, "CarPlay: wireless CarPlay re-dials the iPhone for up to 5 min after a drop", defaultOn = true),
        PerfExperiment(CP_SCREEN_SOCKET,
            "CarPlay: TCP_NODELAY, a receive buffer of at least 176 KB and IP_TOS 0x80 on the video socket; the log says what the kernel granted", defaultOn = true),
        PerfExperiment(CP_SIGNAL_AWARE_DROP, "CarPlay: an iPhone leaving the car's Wi-Fi: weak signal or driver left, from link evidence", defaultOn = true),
        // BYD's renderer is a bare decoder format that shows frames as they are decoded (CP_BASELINE), so it stays off
        // (it was Lab's cp_smooth).
        PerfExperiment(CP_SMOOTH_VIDEO, "CarPlay: pace video frames by their timestamps instead of showing each as it arrives"),
        PerfExperiment(CP_VIDEO_FLUSH,
            "CarPlay: clear a video backlog by flushing the decoder instead of releasing and rebuilding it; falls back to the rebuild if the flush fails"),
        PerfExperiment(CP_VIDEO_OUTPUT_THREAD,
            "CarPlay: decoded frames are released on a dedicated output thread, without the vendor decoder keys of the experimental low-latency decoder", defaultOn = true),
        PerfExperiment(P2P_KEEP_GROUP,
            "Wi-Fi Direct, either engine: keep the group up for the drive (removed after 10 min idle, screen off, Disconnect or another engine), retries re-dial over Bluetooth only, and ask for 5 GHz channel 36 while the car's own Wi-Fi is not joined",
            gate = { if (it.sdk < 29) "API ${it.sdk} < 29" else null }, defaultOn = true),
        // In key order.
    )

    private const val PREFS = "carlink_perf"
    const val TAG = "PERF"

    @Volatile private var registry: PerfExperiments? = null
    @Volatile private var facts: PerfDeviceFacts? = null

    /**
     * Performance logging: the PERF probes, the CarPlay and Android Auto frame traces, the extra link ping and every
     * `PERF` line. Off unless the driver turned it on in Lab (always on in a field build); the app sets it once per
     * process. Measuring never changes behaviour: automatic quality reads the engines' own counters, not these.
     */
    @Volatile @JvmStatic var measure: Boolean = false

    /** Field builds (`-Pcarlink.field=<label>`) alternate experiment variants per session. */
    @Volatile var fieldBuild: Boolean = false
        private set

    fun install(context: Context, fieldBuild: Boolean, buildCode: Int) {
        this.fieldBuild = fieldBuild
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        registry = PerfExperiments(EXPERIMENTS, PrefsStore(prefs), abTesting = fieldBuild, buildCode = buildCode) {
            EventLog.add(TAG, it)
        }
        // SessionManager decides each connection request's experiments on the main thread; the facts
        // scan the codec list, so read them now, off it.
        Thread({ runCatching { facts(context.applicationContext) } }, "carlink-perf-facts").start()
    }

    val experiments: PerfExperiments? get() = registry

    /**
     * The device facts, read once per process and safe to ask from any thread (one scan; others wait
     * for it). The scan walks the codec list, so a caller on the main thread waits for it too.
     */
    fun facts(context: Context): PerfDeviceFacts =
        facts ?: synchronized(this) { facts ?: PerfDeviceFacts.read(context).also { facts = it } }

    /** The Diagnostics export's block: device facts, build kind and each experiment's state. */
    fun exportBlock(context: Context): String = buildString {
        append(facts(context).format())
        append("\nPERF build field=").append(fieldBuild)
        val registry = registry
        if (registry == null || registry.experiments.isEmpty()) {
            append("\nPERF exp none")
        } else {
            registry.current?.let { append("\nPERF exp current session=").append(it.number).append(' ').append(it.token()) }
            for (e in registry.experiments) {
                append("\nPERF exp state ").append(e.key)
                    .append(" override=").append(registry.override(e.key).name.lowercase())
                    .append(" killed=").append(registry.killedBecause(e.key)?.replace(' ', '_') ?: "no")
            }
        }
        // What was learned on this car and why (learn/Learned), so a shared log says why the picture is what it is.
        runCatching { com.carlink.core.learn.Learned.reasons(context) }.getOrNull()?.forEach { append("\nLEARNED ").append(it) }
    }

    private class PrefsStore(private val prefs: SharedPreferences) : PerfStore {
        override fun getString(key: String): String? = prefs.getString(key, null)
        override fun putString(key: String, value: String?) {
            prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
        }
    }
}
