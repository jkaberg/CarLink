package com.carlink.core.connection

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.carlink.core.core.Engine
import com.carlink.core.core.Transport
import com.carlink.core.diagnostics.EventLog
import com.carlink.core.settings.WirelessPath
import com.shilapi.xcertplay.adb.AdbKeys
import com.shilapi.xcertplay.adb.LocalAdb
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Keeps the car's one radio on the phone's channel while a phone is connected over Wi-Fi Direct: no
 * searches for other networks, and off its own 2.4 GHz Wi-Fi.
 *
 * Searching: a car that is on no Wi-Fi looks for one on every channel, 4-7 s each time. On the Tang
 * 22 searches took 41 % of a 7 minute drive (2026-12-19): 19 asked for by Baidu's location service,
 * every 20 s, the rest by Android. Both are stopped for the session. Without Android's, the car
 * cannot join a 2.4 GHz network halfway either.
 *
 * One radio serves both. With the car's Wi-Fi on 2437 MHz and the phone's link on 5200 MHz it hops
 * between them: on a DiLink 3 Tang (2026-12-18) pings took 440-810 ms (p95), the picture fell to
 * 0-11 fps and the link dropped; with the car's Wi-Fi left, 7-15 ms and no drop. Wi-Fi itself stays
 * on (Wi-Fi Direct needs it). A 5 GHz network is left alone: the group follows its channel.
 *
 * An ordinary app may not do this on Android 10, the head unit's own adb shell may
 * ([HomeWifiPauseTool]); only where the driver approved it already, so no dialog can appear.
 *
 * Main thread, except [worker]. The pause is stored before it is made, so a killed CarLink undoes
 * it at its next start.
 */
class HomeWifiPause internal constructor(
    private val enabled: () -> Boolean,
    private val stationMhz: () -> Int,
    /** Runs the tool in the adb shell and returns its output; null without an approved shell. Blocking. */
    private val shell: (String) -> String?,
    private val store: Store,
    private val worker: Executor,
    private val main: Handler,
    private val log: (String) -> Unit,
) {
    interface Store {
        /** The network to join again, [NO_NETWORK] when a pause began but its network is unknown, null when nothing is paused. */
        var paused: Int?
        /** The scan permission of [HomeWifiPauseTool.SCANNERS] was taken away and must be given back. Android keeps it over a restart. */
        var scannersBlocked: Boolean
    }

    enum class Step { PAUSE, KEEP, RESUME }

    private var wanted = false
    private var pausedFor: Engine? = null
    private val resumeLater = Runnable { resume("session over") }

    /** After a start of CarLink: undoes a pause the last process left behind. */
    fun recover() = resume("left by the last run")

    fun onState(state: SessionState) {
        when (if (enabled()) stepFor(state) else Step.RESUME) {
            Step.PAUSE -> {
                main.removeCallbacks(resumeLater)
                // DiPlay switches Android's searches on again when its own session ends, so a change of engine pauses anew.
                val engine = (state as SessionState.Active).request.engine
                if (!wanted || engine != pausedFor) { wanted = true; pausedFor = engine; worker.execute(::pause) }
            }
            Step.KEEP -> main.removeCallbacks(resumeLater)
            Step.RESUME -> if (wanted) {
                main.removeCallbacks(resumeLater)
                main.postDelayed(resumeLater, RESUME_DELAY_MILLIS)
            }
        }
    }

    private fun pause() {
        val mhz = stationMhz()
        val before = store.paused
        val blockedBefore = store.scannersBlocked
        if (before == null) store.paused = NO_NETWORK
        store.scannersBlocked = true
        val answer = parse(shell(if (hops(mhz)) "pause leave" else "pause stay"))
        when {
            answer is Answer.Ok -> {
                // A second pause finds the car off its network already: keep the one to join again.
                store.paused = if (answer.network >= 0 || before == null) answer.network else before
                store.scannersBlocked = answer.scanners || blockedBefore
                log("PERF homewifi event=paused freq=$mhz left=${answer.network >= 0} scanners=${if (answer.scanners) "blocked" else "unchanged"}")
            }
            // Refused with nothing changed, or no shell at all: nothing new to undo.
            answer is Answer.Refused -> {
                store.paused = before
                store.scannersBlocked = blockedBefore
                log("PERF homewifi event=not-paused freq=$mhz reason=${answer.why}")
            }
            else -> {
                log("PERF homewifi event=unclear freq=$mhz")
                undo("no answer")
            }
        }
    }

    private fun resume(why: String) {
        wanted = false
        pausedFor = null
        worker.execute { undo(why) }
    }

    private fun undo(why: String) {
        val network = store.paused ?: return
        val answer = parse(shell("resume $network ${if (store.scannersBlocked) "unblock" else "keep"}"))
        if (answer is Answer.Ok) { // else the retries below, then CarLink's next start
            store.paused = null
            store.scannersBlocked = false
            retries = 0
        }
        log("PERF homewifi event=${if (answer is Answer.Ok) "resumed" else "resume-failed"} reason=${why.replace(' ', '-')}")
        if (answer !is Answer.Ok) main.postDelayed({ if (!wanted) worker.execute { undoAgain(why) } }, RETRY_MILLIS)
    }

    private var retries = 0
    private fun undoAgain(why: String) {
        if (retries++ < MAX_RETRIES) undo(why)
    }

    internal sealed interface Answer {
        /** [network]: the one the car left, [STAYED] when it left none. [scanners]: their permission was taken away just now. */
        data class Ok(val network: Int, val scanners: Boolean) : Answer
        data class Refused(val why: String) : Answer
    }

    companion object {
        const val HEADER = "CARLINK_WIFI"
        const val NO_NETWORK = -1
        /** Paused without leaving a network. */
        const val STAYED = -2
        /** The one Android version the shell commands were proven on (DiLink 3, 2026-12-18); 11 replaced them. */
        const val API = 29
        /** Longer than the pause before a wireless recovery (10 s), so a dropped phone finds the radio free. */
        const val RESUME_DELAY_MILLIS = 30_000L
        private const val RETRY_MILLIS = 5_000L
        private const val MAX_RETRIES = 5
        private const val PREFS = "carlink_home_wifi"
        private const val KEY_NETWORK = "paused_network"
        private const val KEY_SCANNERS = "scanners_blocked"

        fun supported(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk == API

        /** The car's Wi-Fi is on 2.4 GHz, where the phone's link never is. 0 = not joined. */
        fun hops(stationMhz: Int): Boolean = stationMhz in 2400..2500

        fun stepFor(state: SessionState): Step {
            val active = state as? SessionState.Active ?: return Step.RESUME
            if (active.request.transport != Transport.WIRELESS || active.path != WirelessPath.WIFI_DIRECT) return Step.RESUME
            return if (active.phase == SessionState.Phase.Connected) Step.PAUSE else Step.KEEP
        }

        /** Null: the shell ran but said nothing usable, so the state is unknown. */
        internal fun parse(output: String?): Answer? {
            if (output == null) return Answer.Refused("no-adb")
            val fields = output.trim().lineSequence().lastOrNull()?.trim()?.split('|') ?: return null
            if (fields.size < 3 || fields[0] != HEADER) return null
            return if (fields[1] == "OK") fields[2].toIntOrNull()?.let { Answer.Ok(it, fields.getOrNull(3) == "blocked") } else Answer.Refused(fields[2])
        }

        /** Follows [manager]'s sessions from now on. [enabled] is read at every change. */
        fun install(context: Context, manager: SessionManager, enabled: () -> Boolean): HomeWifiPause? {
            if (!supported()) return null
            val app = context.applicationContext
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val pause = HomeWifiPause(
                enabled = enabled,
                stationMhz = { P2pKeepStation.read(app).frequencyMhz },
                shell = { command -> runTool(app, command) },
                store = object : Store {
                    override var paused: Int?
                        get() = if (prefs.contains(KEY_NETWORK)) prefs.getInt(KEY_NETWORK, NO_NETWORK) else null
                        // commit: it must be on disk before the network goes.
                        set(value) { prefs.edit().apply { if (value == null) remove(KEY_NETWORK) else putInt(KEY_NETWORK, value) }.commit() }
                    override var scannersBlocked: Boolean
                        get() = prefs.getBoolean(KEY_SCANNERS, false)
                        set(value) { prefs.edit().putBoolean(KEY_SCANNERS, value).commit() }
                },
                worker = Executors.newSingleThreadExecutor { Thread(it, "carlink-home-wifi") },
                main = Handler(Looper.getMainLooper()),
                log = { EventLog.add("CarLink", it) },
            )
            pause.recover()
            CoroutineScope(SupervisorJob() + Dispatchers.Main).launch { manager.state.collect(pause::onState) }
            return pause
        }

        /** Asks the car to approve CarLink's ADB key, which may show its dialog; true once a shell is there. Blocking. */
        fun requestShell(app: Context): Boolean = runCatching {
            LocalAdb(AdbKeys.load(app)).use { it.connect(mayAsk = true) == LocalAdb.Access.READY }
        }.getOrDefault(false)

        /** Null when no shell is available; "" when the shell broke off while the tool ran. */
        private fun runTool(app: Context, command: String): String? = runCatching {
            LocalAdb(AdbKeys.load(app)).use { adb ->
                if (adb.connect(mayAsk = false) != LocalAdb.Access.READY) return null
                val apk = "'" + app.applicationInfo.sourceDir.replace("'", "'\"'\"'") + "'"
                adb.shell("CLASSPATH=$apk app_process /system/bin ${HomeWifiPauseTool::class.java.name} $command", 10_000) ?: ""
            }
        }.getOrNull()
    }
}
