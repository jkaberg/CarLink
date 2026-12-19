package com.carlink.core.learn

import android.content.Context
import com.carlink.core.connection.CarPlayHevcMemory
import com.carlink.core.connection.Connection
import com.carlink.core.diagnostics.EventLog
import com.carlink.core.perf.Perf

/**
 * Everything CarLink has learned on this car, in one place: [resetAll] forgets it and [reasons] says in plain
 * words what it chose and why (also in the Diagnostics export, [Perf.exportBlock]). No Settings row calls
 * these yet; the screens that own "Reset learned" use this API.
 */
object Learned {
    /** The preference files of every memory: picture and audio ladders, HEVC, wireless paths, Wi-Fi Direct crashes, connection history, the car's pack and consumption. */
    internal val FILES = listOf(
        PrefsLearnedStore.FILE, "carlink_picture_memory", "carlink_path_memory", "carlink_wifi_direct_crash",
        "carlink_connection_profiles", com.carlink.core.connection.aa.EvBatteryFeed.PREFS,
    )

    /** Forgets every learned memory, revives every experiment its kill switch turned off, and logs it. */
    fun resetAll(context: Context) {
        val app = context.applicationContext
        FILES.forEach { app.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().apply() }
        Perf.experiments?.reviveAll()
        CarPlayHevcMemory.suspect = false
        Adaptive.forgetOpen()
        runCatching { Connection.get(app).forgetAllPhones() }
        EventLog.add("CarLink", "Reset learned: picture and audio steps, HEVC and path memory, connection history, battery size, consumption and experiment kills cleared")
    }

    /** "Chosen because" lines for the Diagnostics export, one per remembered decision. */
    fun reasons(context: Context): List<String> {
        val app = context.applicationContext
        val out = ArrayList<String>()
        val store = PrefsLearnedStore(app.getSharedPreferences(PrefsLearnedStore.FILE, Context.MODE_PRIVATE))
        val ladder = LadderMemory(store)
        for (key in store.keys().filter { it.startsWith(LadderMemory.PREFIX) }.sorted()) {
            val state = ladder.state(key.removePrefix(LadderMemory.PREFIX))
            if (state.why.isBlank()) continue
            out += "${describe(key.removePrefix(LadderMemory.PREFIX))}: ${state.why}"
        }
        for (key in store.keys().filter { it.startsWith(Adaptive.AUDIO_PREFIX) }.sorted()) {
            val engine = key.removePrefix(Adaptive.AUDIO_PREFIX).substringBefore('|')
            val aa = engine == "ANDROID_AUTO"
            val ladderA = if (aa) AudioBufferLadder.ANDROID_AUTO else AudioBufferLadder.CARPLAY
            val state = ladderA.decode(store.get(key))
            out += if (aa) "Android Auto music buffer ${AudioBufferLadder.ANDROID_AUTO_MULTIPLIERS[state.index]}x: moved by audio underruns, ${state.cleanSeconds} s clean since"
            else "CarPlay music buffer ${if (state.index >= 1) "raised" else "default"}: moved by audio underruns"
        }
        if (app.getSharedPreferences("carlink_picture_memory", Context.MODE_PRIVATE).getBoolean(CarPlayHevcMemory.KEY_FAILED, false)) {
            out += "CarPlay uses H.264: HEVC gave no picture on this screen before"
        }
        out += com.carlink.core.connection.aa.EvBatteryFeed.consumptionReasons(app)
        Perf.experiments?.let { reg ->
            val killed = reg.experiments.mapNotNull { e -> reg.killedBecause(e.key)?.let { "${e.key} (${it})" } }
            if (killed.isNotEmpty()) out += "Experiments turned off on this car: ${killed.joinToString()}"
        }
        return out
    }

    /** "ANDROID_AUTO|Make/Model|ab:cd:ef:12:34:56|WIFI_DIRECT" as words, the phone shortened to its last digits. */
    private fun describe(key: String): String {
        val p = key.split('|')
        val engine = if (p.getOrNull(0) == "CARPLAY") "CarPlay" else "Android Auto"
        val phone = p.getOrNull(2).orEmpty().takeLast(5)
        return "$engine picture, phone ...$phone via ${p.getOrNull(3)?.lowercase()?.replace('_', ' ') ?: "?"}"
    }
}
