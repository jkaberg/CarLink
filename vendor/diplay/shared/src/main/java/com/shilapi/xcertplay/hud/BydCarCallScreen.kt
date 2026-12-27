package com.shilapi.xcertplay.hud

import android.content.Context
import android.util.Log
import com.shilapi.xcertplay.adb.AdbKeys
import com.shilapi.xcertplay.adb.LocalAdb
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * CarLink: hides BYD's own call screen (an overlay of com.byd.bluetoothcall) while a phone's picture is in
 * front, for both engines, through [BydCarCallScreenTool] on the head unit's adb shell: appops and the answer
 * button's gate need the shell user, and the BYD SDK has no part in either. [BydCallPopupGuard] does the same for
 * DiPlay alone, with a process of its own and shell commands every two seconds. Blocking: call on a background
 * thread.
 */
object BydCarCallScreen {
    internal const val PACKAGE = "com.byd.bluetoothcall"
    private const val TAG = "DiPlay-BYD-CallScreen"
    private const val REPLY_MILLIS = 8_000
    private const val PREFS = "carlink_byd_call_screen"
    private const val KEY_OURS = "hidden_by_carlink"
    private val shell = BydAdbShell(TAG)
    private var adb: LocalAdb? = null
    private var helper: LocalAdb.InteractiveShell? = null

    /** Whether CarLink hid it and has not confirmed putting it back, also from an earlier process. */
    fun isOurs(context: Context): Boolean = prefs(context).getBoolean(KEY_OURS, false)

    /** True once the car confirmed. */
    @Synchronized
    fun set(context: Context, hidden: Boolean): Boolean {
        val ours = isOurs(context)
        if (!hidden && !ours) return true
        shell.run(context, "true") ?: return false // connects, or finds a lost link
        // Written before the change: a process killed in between must still put it back later.
        if (hidden) prefs(context).edit().putBoolean(KEY_OURS, true).commit()
        val reply = ask(context, if (!hidden) "show" else if (ours) "retake" else "hide").orEmpty()
        val done = "popup=0" in reply
        val driversOwn = "popup=already" in reply
        if (driversOwn || (done && !hidden)) prefs(context).edit().putBoolean(KEY_OURS, false).apply()
        return done || driversOwn
    }

    // An idle helper ends itself, so a failure on a link already open gets one fresh helper.
    private fun ask(context: Context, request: String): String? {
        val reused = helper != null
        send(context, request)?.let { return it }
        return if (reused) send(context, request) else null
    }

    private fun send(context: Context, request: String): String? {
        val stream = helper ?: open(context) ?: return null
        return stream.exchangeBounded(request, REPLY_MILLIS) ?: run { close(); null }
    }

    private fun open(context: Context): LocalAdb.InteractiveShell? {
        val client = LocalAdb(AdbKeys.load(context))
        val apk = "'" + context.applicationInfo.sourceDir.replace("'", "'\\''") + "'"
        // setsid: the helper outlives a lost connection, and puts the screen back when its input ends.
        val stream = if (client.connect(mayAsk = false) == LocalAdb.Access.READY) {
            client.openShell("CLASSPATH=$apk setsid app_process /system/bin ${BydCarCallScreenTool::class.java.name}")
        } else null
        if (stream == null) {
            client.close()
            return null
        }
        Log.i(TAG, "call screen helper started")
        adb = client
        helper = stream
        return stream
    }

    private fun close() {
        runCatching { helper?.close() }
        runCatching { adb?.close() }
        helper = null
        adb = null
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * CarLink: runs under the head unit's adb shell through app_process. Each input line is "hide", "retake" or "show";
 * the reply is "popup=…" then "done". Ends with its input, or after [IDLE_MILLIS] without a request while the
 * screen is not hidden, and puts the screen back first.
 */
object BydCarCallScreenTool {
    private const val IDLE_MILLIS = 120_000L

    @JvmStatic
    fun main(args: Array<String>) {
        val ops = BydCarCallScreenOps()
        val last = AtomicLong(System.nanoTime())
        Thread {
            while (ops.hidden || System.nanoTime() - last.get() < TimeUnit.MILLISECONDS.toNanos(IDLE_MILLIS)) Thread.sleep(5_000)
            System.exit(0)
        }.apply { isDaemon = true }.start()
        try {
            while (true) {
                val line = readLine() ?: break
                last.set(System.nanoTime())
                println(runCatching { ops.handle(line.trim()) }.getOrDefault("popup=ERR"))
                print("done\n")
                System.out.flush()
            }
        } finally {
            runCatching { ops.end() }
            System.exit(0)
        }
    }
}

/** CarLink: the helper's side of [BydCarCallScreen]; puts the screen back when the helper ends. */
internal class BydCarCallScreenOps(
    private val gate: (Boolean) -> Unit = BydPhoneAppGate()::set,
    private val command: (List<String>) -> String = ::runCommand,
) {
    var hidden = false
        private set

    fun handle(request: String?): String = when (request) {
        "hide", "retake" -> when {
            hidden -> "popup=0"
            // Blocked before CarLink came: the driver's own choice, not ours to undo.
            request == "hide" && mode() == "ignore" -> "popup=already"
            set("ignore") -> { hidden = true; gate(true); "popup=0" }
            else -> "popup=ERR"
        }
        "show" -> { gate(false); if (set("default")) { hidden = false; "popup=0" } else "popup=ERR" }
        else -> "popup=ERR"
    }

    fun end() { if (hidden) handle("show") }

    private fun set(mode: String): Boolean {
        command(listOf("cmd", "appops", "set", BydCarCallScreen.PACKAGE, OP, mode))
        return mode() == mode
    }

    // "SYSTEM_ALERT_WINDOW: ignore; time=…"; a car that never set it prints "No operations."
    private fun mode(): String = command(listOf("cmd", "appops", "get", BydCarCallScreen.PACKAGE, OP)).let { out ->
        Regex("$OP: (\\w+)").find(out)?.groupValues?.get(1) ?: if ("No operations" in out) "default" else "unknown"
    }

    private companion object {
        const val OP = "SYSTEM_ALERT_WINDOW"

        fun runCommand(words: List<String>): String {
            val process = ProcessBuilder(words).redirectErrorStream(true).start()
            val out = process.inputStream.bufferedReader().readText()
            process.waitFor(2, TimeUnit.SECONDS)
            return out
        }
    }
}
