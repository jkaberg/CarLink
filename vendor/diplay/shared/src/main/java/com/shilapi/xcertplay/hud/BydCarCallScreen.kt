package com.shilapi.xcertplay.hud

import android.content.Context
import java.util.concurrent.TimeUnit

/**
 * CarLink: hides BYD's own call screen (an overlay of com.byd.bluetoothcall) while a phone's picture is in
 * front, for both engines, through the helper that stays. [BydCallPopupGuard] does the same for DiPlay alone,
 * with a process of its own and shell commands every two seconds. Blocking: call on a background thread.
 */
object BydCarCallScreen {
    internal const val PACKAGE = "com.byd.bluetoothcall"
    internal const val HIDE = "carlink popup hide"
    internal const val RETAKE = "carlink popup retake"
    internal const val SHOW = "carlink popup show"
    private const val PREFS = "carlink_byd_call_screen"
    private const val KEY_OURS = "hidden_by_carlink"
    private val shell = BydAdbShell("DiPlay-BYD-CallScreen")

    /** Whether CarLink hid it and has not confirmed putting it back, also from an earlier process. */
    fun isOurs(context: Context): Boolean = prefs(context).getBoolean(KEY_OURS, false)

    /** True once the car confirmed. */
    fun set(context: Context, hidden: Boolean): Boolean {
        val ours = isOurs(context)
        if (!hidden && !ours) return true
        shell.run(context, "true") ?: return false // connects, or finds a lost link
        // Written before the change: a process killed in between must still put it back later.
        if (hidden) prefs(context).edit().putBoolean(KEY_OURS, true).commit()
        val reply = shell.helper(context, if (!hidden) SHOW else if (ours) RETAKE else HIDE).orEmpty()
        val done = "popup=0" in reply
        val driversOwn = "popup=already" in reply
        if (driversOwn || (done && !hidden)) prefs(context).edit().putBoolean(KEY_OURS, false).apply()
        return done || driversOwn
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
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
