package com.carlink.core.connection.aa

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.carlink.core.settings.UnifiedSettings
import com.shilapi.xcertplay.transport.VehicleGear
import com.shilapi.xcertplay.transport.VehicleSpeedReading
import com.shilapi.xcertplay.transport.VehicleSpeedSource

/**
 * Main process: the car's wheel speed and gear for an Android Auto session (Share speed and gear,
 * BYD only). DiPlay's wheel-speed reader (the one CarPlay's dead reckoning uses) reads the car over
 * local ADB 4 times a second; every [POLL_MILLIS] the latest value goes to ":aa" as a
 * [AaProtocol.COMMAND_MOTION] when it changed, and at least every [KEEP_MILLIS] so ":aa" knows it is fresh.
 */
internal class AaMotionFeed(
    context: Context,
    private val settings: () -> UnifiedSettings,
    private val source: () -> VehicleSpeedSource = { com.shilapi.xcertplay.hud.BydNavigationOutputs.wheelSpeed(context.applicationContext) },
    private val handler: Handler = Handler(Looper.getMainLooper()),
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    /** Each speed read (time, m/s), for the learned consumption. Main thread. */
    var onSpeed: (Long, Double) -> Unit = { _, _ -> }
    private var send: ((Intent.() -> Unit) -> Unit)? = null
    private var reader: VehicleSpeedSource? = null
    private var last: Motion? = null
    private var lastSentAt = 0L

    internal data class Motion(val metersPerSecond: Double, val gear: VehicleGear)

    /** The car is read: to share its motion, or because video plays only in P. */
    fun enabled(): Boolean = settings().let { it.shareMotion || video(it) == AaVehicleMotion.Video.IN_PARK }

    /** Extras for every start command. Video needs the sensors too: the phone looks at the gear. */
    fun startExtras(): Intent.() -> Unit {
        val now = settings()
        val video = video(now)
        return {
            putExtra(AaProtocol.EXTRA_MOTION, now.shareMotion || video != AaVehicleMotion.Video.OFF)
            putExtra(AaProtocol.EXTRA_VIDEO, video.name)
        }
    }

    /** Reads while the session runs; [send] posts one command to ":aa". Main thread. */
    fun start(send: (Intent.() -> Unit) -> Unit) {
        stop()
        if (!enabled()) return
        this.send = send
        reader = source().also { it.start() }
        Log.i(TAG, "sharing speed and gear with Android Auto")
        handler.postDelayed(poll, POLL_MILLIS)
    }

    fun stop() {
        handler.removeCallbacks(poll)
        send = null
        last = null
        reader?.let { runCatching { it.stop() } }
        reader = null
    }

    private val poll = object : Runnable {
        override fun run() {
            val to = send ?: return
            reader?.drain()?.let(::latest)?.let { now ->
                val at = clock()
                onSpeed(at, now.metersPerSecond)
                if (now != last || at - lastSentAt >= KEEP_MILLIS) {
                    to { put(now, at) }
                    last = now
                    lastSentAt = at
                }
            }
            handler.postDelayed(this, POLL_MILLIS)
        }
    }

    companion object {
        private const val TAG = "CarLink-Motion"
        const val POLL_MILLIS = 500L
        const val KEEP_MILLIS = 2_000L

        internal fun video(settings: UnifiedSettings): AaVehicleMotion.Video = when {
            settings.videoInAnyGear -> AaVehicleMotion.Video.ANY_GEAR
            settings.videoWhileParked -> AaVehicleMotion.Video.IN_PARK
            else -> AaVehicleMotion.Video.OFF
        }

        internal fun latest(reading: VehicleSpeedReading): Motion? =
            reading.samples.lastOrNull()?.let { Motion(Math.round(it.metersPerSecond * 10) / 10.0, reading.gear) } // 0.1 m/s: noise is no change

        /**
         * The extras of one reading. The parking brake follows P: BYD's electric parking brake sets
         * itself in P, and no read of the brake itself is confirmed.
         */
        internal fun Intent.put(motion: Motion, takenAt: Long) {
            putExtra(AaProtocol.EXTRA_SPEED_MPS, motion.metersPerSecond)
            putExtra(AaProtocol.EXTRA_GEAR, motion.gear.name)
            putExtra(AaProtocol.EXTRA_PARKING_BRAKE, motion.gear == VehicleGear.PARK)
            putExtra(AaProtocol.EXTRA_MOTION_TAKEN_AT, takenAt)
        }
    }
}
