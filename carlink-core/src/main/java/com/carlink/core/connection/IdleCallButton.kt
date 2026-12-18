package com.carlink.core.connection

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock

/**
 * A BYD wheel's answer button without a call opens the phone's assistant. Not while the car itself knows of a
 * call the phone has not told us about yet, and not right after one: the driver meant that call.
 */
class IdleCallButton(
    private val carHasCall: () -> Boolean,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    @Volatile private var lastCall: Long? = null

    /** The phone has a call, or had one until now. */
    fun onCall() { lastCall = now() }

    fun opensAssistant(): Boolean {
        if (carHasCall()) { onCall(); return false }
        return lastCall?.let { now() - it >= AFTER_CALL_MILLIS } ?: true
    }

    companion object {
        const val AFTER_CALL_MILLIS = 4_000L

        /** The car's hands-free call, which BYD's window manager keeps in `sys.isincall`, or any ringing. */
        fun carHasCall(context: Context): Boolean =
            context.getSystemService(AudioManager::class.java)?.mode == AudioManager.MODE_RINGTONE ||
                runCatching {
                    Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, "sys.isincall")
                }.getOrNull() == "true"
    }
}
