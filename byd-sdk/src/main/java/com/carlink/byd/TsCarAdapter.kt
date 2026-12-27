package com.carlink.byd

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import kotlin.math.roundToInt

/**
 * DiLink 5's TS car adapter (`com.ts.lib.caradapter.CarAdapterManager`, in the firmware of a Sealion 7, Android 11): the
 * car's speed, gear and battery where the BYD SDK ([BydCar]) refuses this app or is missing. Used only as the fallback
 * when [BydCar] gives no value, so DiLink 3 and 4 never reach it.
 *
 * The adapter binds to the car service itself: [getInstance] then `connect()`, and `isCarServiceBound()` says when its
 * managers (`getCarAdapterManager(name)`) answer. A manager is taken on a read, never in a callback (the adapter's
 * connection callback holds a lock `getCarAdapterManager` waits for), and dropped while unbound, since a new connection
 * serves new managers. Readings, as Sealion 7 owners found them (google-maps-automotive-patches issue #33, byd-trip-stats):
 * - `sensor.getCurrentSpeed()`: km/h; outside 0..[MAX_KMH] is a failed read.
 * - `body.getShiftMode()`: 1 P, 3 N, 4 D, the BYD gearbox codes. R is never taken as R: in R the 360° camera restarts
 *   the adapter's service, and 2 was never seen; any other value is an unknown gear.
 * - `general.getElecPercentageValue()` (%), `getEvRemainingBatteryPower()` (kWh): 0 before the car reports and -10 on
 *   an error. `getMileageUnit()` 0 km, 1 miles; `getTotalElecConPhmValue()` the car's average kWh/100 km when
 *   `getElecConsUnit()` is 0. A range getter is not confirmed: [battery] tries the SDK's statistic names and otherwise
 *   works the range out from the remaining energy and that average.
 *
 * Every call blocks for a Binder transaction: keep it off the main thread ([present] alone is free).
 */
object TsCarAdapter {
    const val ADAPTER_CLASS = "com.ts.lib.caradapter.CarAdapterManager"
    private const val TAG = "CarLink-TsCar"
    internal const val MAX_KMH = 282.0
    internal const val TS_PARK = 1
    internal const val TS_NEUTRAL = 3
    internal const val TS_DRIVE = 4
    private const val TS_METRIC = 0
    private const val TS_MILES = 1
    private const val KM_PER_MILE = 1.609344
    private const val SENSOR = "sensor"
    private const val BODY = "body"
    private const val GENERAL = "general"
    /** While unbound, `connect()` again at most this often; a failed `getInstance` is tried again after [RETRY_INIT_MILLIS]. */
    internal const val RECONNECT_MILLIS = 5_000L
    internal const val RETRY_INIT_MILLIS = 30_000L
    private const val ERRORS_LOGGED = 8

    /** One battery reading. [rangeKm] is the car's own when the adapter gives it, else remaining energy ÷ the car's average. */
    data class Battery(val percent: Double, val remainingKwh: Double, val rangeKm: Int?, val consumptionKwhPer100Km: Double?)

    /** Where the logs also go (CarLink's event log). */
    @Volatile var logSink: ((String) -> Unit)? = null

    @Volatile private var base: Context? = null
    private val lock = Any()
    private var type: Class<*>? = null
    private var adapter: Any? = null
    private var initAt = 0L
    private var connectAt = 0L
    private var wasBound = false
    private val managers = HashMap<String, Any>()
    private val getters = HashMap<String, Method>()
    private val missing = HashSet<String>()
    private val firstValues = HashSet<String>()
    private var errors = 0

    fun install(context: Context) {
        if (base == null) base = context.applicationContext
    }

    /** Whether this firmware has the adapter (DiLink 5). No Binder call. */
    val present: Boolean by lazy { adapterType() != null }

    /** km/h, or null. */
    fun speedKmh(): Double? = number(SENSOR, "getCurrentSpeed")?.takeIf { it in 0.0..MAX_KMH }

    /** The gear as a BYD gearbox code (1 P, 3 N, 4 D), or null: unknown, R included. */
    fun gearCode(): Int? = number(BODY, "getShiftMode")?.let(::gear)

    internal fun gear(raw: Double): Int? = raw.toInt().takeIf { raw == it.toDouble() && (it == TS_PARK || it == TS_NEUTRAL || it == TS_DRIVE) }

    /** The traction battery, or null while the car has not reported it. */
    fun battery(): Battery? {
        val percent = number(GENERAL, "getElecPercentageValue")?.takeIf { it > 0 && it <= 100 } ?: return null
        val kwh = number(GENERAL, "getEvRemainingBatteryPower")?.takeIf { it > 0 && it < 150 } ?: return null
        val miles = number(GENERAL, "getMileageUnit")?.toInt() == TS_MILES
        val consumption = number(GENERAL, "getTotalElecConPhmValue")
            ?.takeIf { number(GENERAL, "getElecConsUnit")?.toInt() == TS_METRIC && it in 5.0..60.0 }
        val own = (number(GENERAL, "getElecDrivingRangeValue") ?: number(GENERAL, "getElecDrivingRange"))
            ?.takeIf { it > 0 && it < 3000 }?.let { if (miles) it * KM_PER_MILE else it }
        return Battery(percent, kwh, range(own, kwh, consumption), consumption)
    }

    internal fun range(own: Double?, kwh: Double, consumption: Double?): Int? =
        own?.roundToInt() ?: consumption?.let { (kwh / it * 100).roundToInt() }

    /**
     * Whether the adapter answers. Blocking: waits up to [waitMillis] for the first bind (it binds on its own after
     * `connect()`), then reads the gear.
     */
    fun answers(waitMillis: Long = 3_000L): Boolean {
        if (!present) return false
        val until = SystemClock.elapsedRealtime() + waitMillis
        while (true) {
            if (gearCode() != null || speedKmh() != null) return true
            if (SystemClock.elapsedRealtime() >= until) return false
            Thread.sleep(200)
        }
    }

    private fun adapterType(): Class<*>? = type ?: runCatching { Class.forName(ADAPTER_CLASS) }.getOrNull()?.also { type = it }

    private fun number(manager: String, method: String): Double? = synchronized(lock) {
        val target = manager(manager) ?: return null
        val key = "$manager.$method"
        if (key in missing) return null
        val getter = getters[key] ?: runCatching { target.javaClass.getMethod(method) }.getOrNull()?.also { getters[key] = it } ?: run {
            missing += key
            log("$key: no such getter")
            return null
        }
        return try {
            val value = (getter.invoke(target) as? Number)?.toDouble()?.takeIf { it.isFinite() }
            if (value != null && firstValues.add(key)) log("first $key answer")
            value
        } catch (e: Throwable) {
            // The manager may belong to a connection that went: take a new one on the next read.
            managers.remove(manager)
            if (errors++ < ERRORS_LOGGED) log("$key failed: ${describe(e)}")
            null
        }
    }

    private fun manager(name: String): Any? {
        val adapter = adapter() ?: return null
        if (!bound(adapter)) return null
        managers[name]?.let { return it }
        return try {
            adapterType()?.getMethod("getCarAdapterManager", String::class.java)?.invoke(adapter, name)
                ?.also { managers[name] = it }
        } catch (e: Throwable) {
            if (errors++ < ERRORS_LOGGED) log("manager $name failed: ${describe(e)}")
            null
        }
    }

    private fun adapter(): Any? {
        adapter?.let { return it }
        val type = adapterType() ?: return null
        val context = base ?: return null
        val now = SystemClock.elapsedRealtime()
        if (initAt != 0L && now - initAt < RETRY_INIT_MILLIS) return null
        initAt = now
        return try {
            type.getMethod("getInstance", Context::class.java).invoke(null, context)?.also {
                adapter = it
                log("adapter found; connecting")
                connect(it)
            }
        } catch (e: Throwable) {
            log("adapter unavailable: ${describe(e)}")
            null
        }
    }

    private fun bound(adapter: Any): Boolean {
        val bound = runCatching { adapterType()?.getMethod("isCarServiceBound")?.invoke(adapter) == true }.getOrDefault(false)
        if (bound != wasBound) {
            wasBound = bound
            log(if (bound) "bound" else "not bound")
        }
        if (!bound) {
            managers.clear()
            if (SystemClock.elapsedRealtime() - connectAt >= RECONNECT_MILLIS) connect(adapter)
        }
        return bound
    }

    private fun connect(adapter: Any) {
        connectAt = SystemClock.elapsedRealtime()
        runCatching { adapterType()?.getMethod("connect")?.invoke(adapter) }
            .onFailure { if (errors++ < ERRORS_LOGGED) log("connect failed: ${describe(it)}") }
    }

    private fun describe(e: Throwable): String {
        val cause = (e as? InvocationTargetException)?.targetException ?: e
        return "${cause.javaClass.simpleName}: ${cause.message}"
    }

    private fun log(message: String) {
        Log.i(TAG, message)
        logSink?.let { runCatching { it(message) } }
    }

    /** Tests only. */
    internal fun resetForTest() = synchronized(lock) {
        base = null
        type = null
        adapter = null
        initAt = 0L
        connectAt = 0L
        wasBound = false
        managers.clear()
        getters.clear()
        missing.clear()
        firstValues.clear()
        errors = 0
        logSink = null
    }
}
