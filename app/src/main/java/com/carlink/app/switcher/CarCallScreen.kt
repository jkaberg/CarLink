package com.carlink.app.switcher

import android.content.Context
import com.carlink.core.connection.Connection
import com.carlink.core.settings.UnifiedSettingsStore
import com.carlink.core.settings.VehicleProfile
import com.shilapi.xcertplay.hud.BydCarCallScreen
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Calls on a BYD are answered on CarPlay's or Android Auto's own screen: while one is in front, the car's call
 * screen would cover it with a second Answer and Hang up. It is back as soon as the driver looks at anything else.
 */
internal object CarCallScreen {
    private const val RETRY_SECONDS = 10L
    private const val CHECK_SECONDS = 60L
    private val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "carlink-call-screen").apply { isDaemon = true } }
    @Volatile private var projectionInFront = false
    private var retry: ScheduledFuture<*>? = null // worker only

    fun onFront(context: Context, projection: Boolean) {
        if (projection == projectionInFront && projection) return
        projectionInFront = projection
        refresh(context)
    }

    /** Also after the setting changed. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        worker.execute { apply(app) }
    }

    private fun apply(app: Context) {
        retry?.cancel(false)
        retry = null
        val hide = projectionInFront && Connection.vehicleProfile(app) == VehicleProfile.BYD_DILINK &&
            UnifiedSettingsStore(app).load().hidesCarCallScreen(VehicleProfile.BYD_DILINK)
        if (!hide && !BydCarCallScreen.isOurs(app)) return
        val done = runCatching { BydCarCallScreen.set(app, hide) }.getOrDefault(false)
        // Looked at again while hidden: a helper that lost its link has put the screen back.
        if (!done || hide) retry = worker.schedule({ apply(app) }, if (done) CHECK_SECONDS else RETRY_SECONDS, TimeUnit.SECONDS)
    }
}
