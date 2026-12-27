package com.carlink.core.settings

import android.content.Context
import com.carlink.byd.BydCar

/**
 * Whether "Share car data" is on before the driver chose: on for a BYD DiLink whose BYD system answers CarLink (without
 * that the switch would only produce a failing reader). Learned once, off the main thread, and remembered; [defaultOn]
 * is a plain flag, read by [UnifiedSettings] with no disk access.
 */
object CarDataSharing {
    const val KEY_CAR_DATA_READY = "car_data_ready"
    private const val PREFS = "carlink_unified"

    @Volatile var defaultOn: Boolean = false

    /** Remembers an answer seen elsewhere (the Settings check). */
    fun markReady(context: Context) {
        defaultOn = true
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_CAR_DATA_READY, true).apply()
    }

    /**
     * Once per app start while unknown, on a DiLink only: one read through the BYD SDK, else DiLink 5's TS car adapter. Blocking: call on a background
     * thread. Returns whether the car answers.
     */
    fun probe(context: Context): Boolean {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_CAR_DATA_READY, false)) { defaultOn = true; return true }
        if (!com.carlink.core.detect.HeadUnitDetector.isDiLink(app)) return false
        // DiLink 5 (Sealion 7): the BYD SDK refuses CarLink, the TS car adapter answers instead.
        val ready = BydCar.answers() || com.carlink.byd.TsCarAdapter.answers()
        if (ready) markReady(app)
        return ready
    }
}
