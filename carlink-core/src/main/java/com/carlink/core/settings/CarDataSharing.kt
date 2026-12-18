package com.carlink.core.settings

import android.content.Context
import com.shilapi.xcertplay.hud.BydAdbAccess

/**
 * Whether "Share car data" is on before the driver chose: on for a BYD DiLink whose local ADB the car has approved
 * (DiPlay's reader needs that approval, so without it the switch would only produce a failing reader). The approval
 * is learned once, off the main thread, and remembered; [defaultOn] is a plain flag, read by [UnifiedSettings] with no disk access.
 */
object CarDataSharing {
    const val KEY_ADB_READY = "adb_ready"
    private const val PREFS = "carlink_unified"

    @Volatile var defaultOn: Boolean = false

    /** Remembers an approval seen elsewhere (the Settings check, a session's reader). */
    fun markReady(context: Context) {
        defaultOn = true
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ADB_READY, true).apply()
    }

    /**
     * Once per app start while unknown, on a DiLink only: a quiet ADB handshake (never asks the car). Blocking, up to
     * the ADB connect time: call on a background thread. Returns whether it is approved.
     */
    fun probe(context: Context): Boolean {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ADB_READY, false)) { defaultOn = true; return true }
        if (VehicleProfile.detect(app) != VehicleProfile.BYD_DILINK) return false
        val ready = runCatching { BydAdbAccess.checkState(app, mayAsk = false) == BydAdbAccess.State.READY }.getOrDefault(false)
        if (ready) markReady(app)
        return ready
    }
}
