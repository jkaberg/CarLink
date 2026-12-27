package com.shilapi.xcertplay.hud

import android.content.Context
import android.os.Binder
import android.os.IBinder
import android.util.Log
import com.carlink.byd.BydCar
import java.lang.reflect.Method
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

/**
 * The car's own ambient-light music rhythm, running while CarPlay music plays.
 *
 * On a 2024 Tang (DiLink 5, Android 12) the rhythm lives in system_server
 * (`com.android.server.audio.visualizer`). A music app calls BYD's `IAudioService.startAudioOutput(package, token)`,
 * and system_server starts a Visualizer on the output mix and sends colours to the lamp ECU, following whatever
 * plays, until `stopAudioOutput` or the token's process dies. It starts only for BYD's own music apps (its media
 * centre, Kuwo, Kugou, NetEase, QQ Music), so DiPlay names the media centre. The car's ambient-light menu
 * keeps the colours and effects, and its music rhythm switch must be on.
 *
 * CarLink: the call is made only from the app's own process ([BydCarMusicRhythmDirect]), and the bands go to the
 * lamp controller through BYD's SDK in the same process ([BydCar]); no ADB, no app_process helper.
 */
object BydCarMusicRhythm {
    private const val TAG = "DiPlay-CarRhythm"
    // A failed start is tried again, a little later each time, while the music still plays.
    private const val RETRY_MILLIS = 2_000L
    private const val MAX_RETRIES = 3
    private val executor = Executors.newSingleThreadScheduledExecutor { Thread(it, "diplay-car-rhythm").apply { isDaemon = true } }
    /** The way the call is made; tests replace it. */
    internal var call: BydCarMusicRhythmCall = BydCarMusicRhythmDirect // CarLink: the only way
    @Volatile private var wanted = false
    private var running = false
    private var failures = 0

    /** Starts or stops the car's rhythm; repeated calls with the same state do nothing. */
    fun setPlaying(context: Context, value: Boolean) {
        if (wanted == value) return
        wanted = value
        val app = context.applicationContext
        executor.execute {
            failures = 0
            apply(app)
        }
    }

    /**
     * Sends the played music's 16 band magnitudes (1 to 15) to the car's lamp controller while the rhythm runs. On
     * a head unit whose audio service starts no spectrum of its own, the rhythm stays dark without them. The latest
     * bands replace any still waiting, so a slow call never builds a queue.
     */
    fun sendBands(context: Context, bands: IntArray) {
        if (!BydCarMusicRhythmBands.valid(bands)) return
        val app = context.applicationContext
        if (waitingBands.getAndSet(bands) != null) return
        executor.execute {
            val latest = waitingBands.getAndSet(null) ?: return@execute
            if (!running) return@execute
            call.sendBands(app, latest)
        }
    }

    private val waitingBands = java.util.concurrent.atomic.AtomicReference<IntArray?>(null)

    /** Whether this head unit's audio service has the call, reachable from the app's process; nothing is started. */
    fun checkSupport(context: Context): CompletableFuture<Boolean> {
        val result = CompletableFuture<Boolean>()
        val app = context.applicationContext
        executor.execute {
            val supported = runCatching { call.supported(app) }.getOrDefault(false)
            Log.i(TAG, "check supported=$supported")
            result.complete(supported)
        }
        return result
    }

    private fun apply(context: Context) {
        if (wanted == running) return
        if (running) {
            call.stop(context)
            running = false
        } else {
            running = call.start(context)
            if (!running) retry(context) else failures = 0
        }
        Log.i(TAG, "car music rhythm ${if (running) "on" else "off"}")
    }

    private fun retry(context: Context) {
        if (!wanted || failures >= MAX_RETRIES) return
        failures++
        Log.i(TAG, "start again in ${RETRY_MILLIS * failures} ms (attempt $failures)")
        executor.schedule({ apply(context) }, RETRY_MILLIS * failures, java.util.concurrent.TimeUnit.MILLISECONDS)
    }
}

/** One way to make BYD's start/stop call; [BydCarMusicRhythm] calls it only on its own thread. */
internal interface BydCarMusicRhythmCall {
    /** Whether this way can reach the call; nothing is started. */
    fun supported(context: Context): Boolean
    /** Starts the car's rhythm; false when this way could not. */
    fun start(context: Context): Boolean
    /** Stops the rhythm this way started. */
    fun stop(context: Context)
    /** Sends the 16 rhythm bands to the lamp controller; false when they did not go out. */
    fun sendBands(context: Context, bands: IntArray): Boolean
}

/**
 * Makes the call from the app's own process, by reflection on the hidden `IAudioService`. On a 2024 Tang (DiLink 5,
 * Android 12L) ART logs the access as `blocked, reflection, denied` and still lets it through; on Android 9 and 10
 * the members are exempted first. A head unit that enforces the block hides the method, so [supported] and [start]
 * return false there.
 */
internal object BydCarMusicRhythmDirect : BydCarMusicRhythmCall {
    private const val TAG = "DiPlay-CarRhythm"
    // One token for the whole process, so a stop ends the session its start opened; the head unit also drops the
    // session when the process dies.
    private val token = Binder()
    private var bandsFailed = false

    override fun supported(context: Context): Boolean = runCatching { BydCarMusicRhythmTool.audio() }
        .onFailure { Log.i(TAG, "no direct call: ${describe(it)}") }.isSuccess

    override fun start(context: Context): Boolean = call(start = true)

    override fun stop(context: Context) { call(start = false) }

    // CarLink: BYD's SDK in this process, as the audio service does it for BYD's own music apps.
    override fun sendBands(context: Context, bands: IntArray): Boolean {
        val type = BydCar.deviceType("AUDIO")
        val sent = type != null && BydCar.setIntArray(type, BydCarMusicRhythmBands.featureIds(), bands) == 0
        if (!sent && !bandsFailed) Log.w(TAG, "rhythm bands not sent (audio device ${type ?: "missing"}; ${BydCar.state})")
        bandsFailed = !sent
        return sent
    }

    private fun call(start: Boolean): Boolean = runCatching {
        val audio = BydCarMusicRhythmTool.audio()
        if (start) audio.startRhythm(token) else audio.stopRhythm(token)
    }.onFailure { Log.w(TAG, "direct ${if (start) "start" else "stop"} failed: ${describe(it)}") }.isSuccess

    private fun describe(error: Throwable): String = (error.cause ?: error).let { "${it.javaClass.simpleName}: ${it.message}" }
}

/** BYD's start/stop calls on the audio service (CarLink: the app_process entry point is gone). */
object BydCarMusicRhythmTool {
    /** BYD's media centre: the head unit starts its music rhythm only for its own music apps. */
    const val MEDIA_CENTRE = "com.byd.mediacenter"

    internal class Audio(val service: Any, val start: Method, val stop: Method) {
        /** Names the media centre, as BYD's own music apps do. */
        fun startRhythm(token: IBinder) { start.invoke(service, MEDIA_CENTRE, token) }

        /**
         * The 2024 Tang's `stopAudioOutput` takes the start's token; the 2023 Han's takes only the package and
         * stops the session that package opened.
         */
        fun stopRhythm(token: IBinder) {
            if (stop.parameterTypes.size == 2) stop.invoke(service, MEDIA_CENTRE, token)
            else stop.invoke(service, MEDIA_CENTRE)
        }
    }

    /** BYD's start/stop calls on the audio service; throws where the service lacks them or they are hidden. */
    internal fun audio(): Audio {
        // CarLink: Android 9 and 10 block these non-SDK members in an app; exempt exactly them (no effect elsewhere).
        com.shilapi.xcertplay.compat.HiddenApiExemptions.add(arrayOf("Landroid/os/ServiceManager;->getService", "Landroid/media/IAudioService")) // CarLink
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, "audio") as IBinder
        val service = checkNotNull(Class.forName("android.media.IAudioService\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder))
        return find(service)
    }

    /** BYD's calls on [service]: `startAudioOutput(String, IBinder)` and either form of `stopAudioOutput`. */
    internal fun find(service: Any): Audio = Audio(service,
        service.javaClass.getMethod("startAudioOutput", String::class.java, IBinder::class.java),
        runCatching { service.javaClass.getMethod("stopAudioOutput", String::class.java, IBinder::class.java) }
            .getOrElse { service.javaClass.getMethod("stopAudioOutput", String::class.java) })
}

/**
 * The 16 band magnitudes the car's lamp controller takes for its music rhythm. BYD's audio service sends them as
 * `BYDAutoAudioDevice.setAmbientLightFreq` for its own music apps: values 1 to 15, one per feature id from
 * [FIRST_FEATURE_ID], 4 apart.
 */
internal object BydCarMusicRhythmBands {
    const val COUNT = 16
    private const val FIRST_FEATURE_ID = 774897672
    private const val FEATURE_STEP = 4
    private val ids = IntArray(COUNT) { FIRST_FEATURE_ID + FEATURE_STEP * it }

    fun valid(bands: IntArray): Boolean = bands.size == COUNT && bands.all { it in 1..15 }

    fun featureIds(): IntArray = ids
}
