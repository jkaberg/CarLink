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
    // Android Auto experiments, in key order.
    const val AA_AAC_MEDIA_AUDIO = "aa-aac-media-audio"
    const val AA_ACK_AFTER_DECODE = "aa-ack-after-decode"
    const val AA_ACK_BUDGET = "aa-ack-budget"
    const val AA_PING_FAILFAST = "aa-ping-failfast"
    const val AA_READER_URGENT_AUDIO = "aa-reader-urgent-audio"
    const val AA_SOCKET_BUFFER_64K = "aa-socket-buffer-64k"
    const val AA_VIDEO_CONFIG_BYD = "aa-video-config-byd"
    const val AA_WIFI_LOW_LATENCY = "aa-wifi-low-latency"

    /** Every experiment CarLink knows (docs/perf/LEDGER.md has a row for each). */
    val EXPERIMENTS: List<PerfExperiment> = listOf(
        // Experiments go here, in key order.
        PerfExperiment(AA_AAC_MEDIA_AUDIO, "Android Auto, wireless: media audio as AAC-LC 48 kHz stereo instead of PCM (BYD's offer)"),
        PerfExperiment(AA_ACK_AFTER_DECODE,
            "Android Auto: ack each video frame when the decoder releases it (window 16), show every decoded frame, no keyframe request on a drop",
            killThreshold = 3),
        PerfExperiment(AA_ACK_BUDGET, "Android Auto: hold back acks so frames in flight x decode time stay near 250 ms (only has an effect with aa-ack-after-decode on)"),
        // Gated to a BYD, Android Auto and automatic wireless by `AaCarHotspotPolicy` (it needs the
        // driver's chosen vehicle, which the device facts do not carry); here it only needs a Wi-Fi AP.
        PerfExperiment(
            key = "aa-car-hotspot",
            summary = "Android Auto tries the car's own hotspot before Wi-Fi Direct (BYD)",
        ),
        PerfExperiment(AA_PING_FAILFAST, "Android Auto: end the session when the phone answers no head unit ping for 3 s (BYD's teardown)"),
        PerfExperiment(AA_READER_URGENT_AUDIO, "Android Auto: socket reader thread at URGENT_AUDIO (-19) instead of -16"),
        PerfExperiment(AA_SOCKET_BUFFER_64K, "Android Auto: 64 KB socket receive buffer (BYD's) instead of 256 KB"),
        PerfExperiment(AA_VIDEO_CONFIG_BYD, "Android Auto: video configuration with real_density and decoder_additional_depth = 1 (BYD's offer)"),
        PerfExperiment(AA_WIFI_LOW_LATENCY, "Android Auto: Wi-Fi lock WIFI_MODE_FULL_LOW_LATENCY while projecting",
            gate = { if (it.sdk < 29) "API ${it.sdk} < 29" else null }),
    )

    private const val PREFS = "carlink_perf"
    const val TAG = "PERF"

    @Volatile private var registry: PerfExperiments? = null
    @Volatile private var facts: PerfDeviceFacts? = null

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
    }

    private class PrefsStore(private val prefs: SharedPreferences) : PerfStore {
        override fun getString(key: String): String? = prefs.getString(key, null)
        override fun putString(key: String, value: String?) {
            prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
        }
    }
}
