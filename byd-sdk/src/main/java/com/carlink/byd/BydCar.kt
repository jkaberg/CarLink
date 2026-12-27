package com.carlink.byd

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * The BYD SDK (`android.hardware.bydauto`, part of DiLink's framework), called from the app's own process: the only way
 * CarLink, DiPlay and DiAuto reach the car's data. There is no ADB path behind it: a head unit without the SDK, or
 * one whose autoservice refuses the app, has no car data.
 *
 * On DiLink 3 the SDK checks its `BYDAUTO_*` permissions in the caller's process, against the Context it is handed, so
 * [PermissionContext] grants them (wheregoes/byd-apps' BydPermissionContext, Overdrive's PermissionBypassContext).
 * Reads and writes go through `BYDAutoDeviceManager.getInt/getDouble/setInt/setIntArray/getBuffer/setBuffer(device,
 * featureId)`, the calls each device's own getters make. Device objects ([device]) are built with the same context, for
 * the SDK's named methods (setMediaState, sendAutoNaviStatus, ...). Feature ids are best taken by name ([fid]): the SDK's
 * own per-platform value (DiLink 3, 4 and 5 differ).
 *
 * Every call blocks for one Binder transaction: keep it off the main thread. Research:
 * design/RESEARCH_2026-11_BYD_CAR_DATA.md, Part 5.
 */
object BydCar : BydCarApi {
    enum class State {
        /** Not opened yet. */
        UNTRIED,
        /** No BYD SDK in this firmware (not a DiLink). */
        MISSING,
        /** Answered at least once in this process. */
        READY,
        /** autoservice refused this app before it ever answered; tried again after a while. */
        REFUSED,
        /** The SDK could not be opened, or never answered; tried again after a while. */
        BROKEN,
    }

    private const val TAG = "CarLink-BydCar"
    private const val PKG = "android.hardware.bydauto"
    private const val MANAGER = "$PKG.BYDAutoDeviceManager"
    private const val IDS = "$PKG.BYDAutoFeatureIds"
    private const val CONSTANTS = "$PKG.BYDAutoConstants"
    private const val PERMISSION_PREFIX = "android.permission.BYDAUTO_"

    /** Gearbox mode (GEARBOX_AUTO_MODE_TYPE): the same address on DiLink 3, 4 and 5; [answers] reads it. */
    const val GEARBOX_DEVICE = 1011
    const val GEARBOX_MODE = 555745336

    /** Refusals in a row, before any answer, that end the SDK for this process. */
    internal const val REFUSALS_TO_STOP = 3
    /** Other failures in a row, before any answer, after which the SDK is given up for this process. */
    internal const val FAILURES_TO_STOP = 30
    private const val FIRST_ANSWERS_LOGGED = 40
    private const val ERRORS_LOGGED = 8
    private const val SUMMARY_EVERY_MILLIS = 10 * 60_000L
    /** A broken SDK (autoservice not up yet at boot, say) is tried again after this; a refusal after [REFUSED_RETRY_MILLIS]. */
    internal const val BROKEN_RETRY_MILLIS = 30_000L
    internal const val REFUSED_RETRY_MILLIS = 5 * 60_000L

    /** Where [BydCar] writes its lines; the host may add its own log (CarLink: carlink.log). Logcat always gets them. */
    @Volatile var logSink: ((String) -> Unit)? = null

    @Volatile var state = State.UNTRIED
        private set
    @Volatile private var base: Context? = null
    @Volatile private var permissionContext: Context? = null
    private var manager: Any? = null
    private val methods = ConcurrentHashMap<String, Method>()
    private val devices = ConcurrentHashMap<String, Any>()

    private val answers = AtomicInteger()
    private val refusals = AtomicInteger()
    private val failures = AtomicInteger()
    private val refusedInARow = AtomicInteger()
    private val failedInARow = AtomicInteger()
    private val errorsLogged = AtomicInteger()
    private val loggedAddresses = java.util.Collections.synchronizedSet(HashSet<Long>())
    @Volatile private var summaryAt = 0L
    @Volatile private var retryAt = 0L
    private val retries = AtomicInteger()
    private const val RETRIES_LOGGED = 3
    private val constants = ConcurrentHashMap<String, Int>()
    private val missingConstants = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Gives the SDK the app's context. Cheap: nothing is loaded before the first call. Any process, any time. */
    fun install(context: Context) {
        if (base == null) base = context.applicationContext
        TsCarAdapter.install(context) // DiLink 5's fallback for speed, gear and battery
    }

    val ready: Boolean get() = state == State.READY

    /** The permission-granting context the SDK's devices are built with; null without the SDK. */
    fun context(): Context? = if (open()) permissionContext else null

    /** Whether the SDK answers this process. Blocking: one read when nothing has answered yet. */
    fun answers(): Boolean = ready || getInt(GEARBOX_DEVICE, GEARBOX_MODE) != null

    /** BYDAutoDeviceManager.getInt (the shell's autoservice transaction 5). Values such as -10011 (unsupported) pass through. */
    override fun getInt(device: Int, fid: Int): Int? = call(device, fid) {
        (invoke("getInt", device, fid) as? Int)?.takeIf { it != Int.MIN_VALUE }
    }

    /** BYDAutoDeviceManager.getDouble, autoservice's float (transaction 7). */
    override fun getFloat(device: Int, fid: Int): Float? = call(device, fid) {
        (invoke("getDouble", device, fid) as? Double)?.takeIf { !it.isNaN() }?.toFloat()
    }

    /** BYDAutoDeviceManager.getBuffer. */
    override fun getBuffer(device: Int, fid: Int): ByteArray? = call(device, fid) { invoke("getBuffer", device, fid) as? ByteArray }

    /** BYDAutoDeviceManager.setInt (transaction 6); the SDK's result code, 0 on success. */
    override fun setInt(device: Int, fid: Int, value: Int): Int? = call(device, fid) { invoke("setInt", device, fid, value) as? Int }

    /** BYDAutoDeviceManager.setIntArray: several features of one device in one call; 0 on success. */
    override fun setIntArray(device: Int, fids: IntArray, values: IntArray): Int? =
        call(device, fids.firstOrNull() ?: 0) { invoke("setIntArray", device, fids, values) as? Int }

    /** BYDAutoDeviceManager.setBuffer; 0 on success. */
    override fun setBuffer(device: Int, fid: Int, value: ByteArray): Int? = call(device, fid) { invoke("setBuffer", device, fid, value) as? Int }

    /**
     * One of the SDK's device objects by its class under `android.hardware.bydauto`, such as
     * `instrument.BYDAutoInstrumentDevice`, built once per process with [context]. Null without the SDK or when it
     * cannot be built (logged once). Call its methods with [invokeOn].
     */
    fun device(className: String): Any? {
        if (!open()) return null
        devices[className]?.let { return it }
        return try {
            val type = Class.forName("$PKG.$className")
            val made = try {
                type.getMethod("getInstance", Context::class.java).invoke(null, permissionContext)
            } catch (_: NoSuchMethodException) {
                type.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(permissionContext)
            } ?: error("getInstance returned null")
            devices.putIfAbsent(className, made) ?: made
        } catch (error: Throwable) {
            failed(0, 0, cause(error), "device $className")
            null
        }
    }

    /**
     * Calls [name] on [target] (a [device]) with [args], matching the parameter types by the arguments' (Int and
     * Boolean as primitives). Returns its result, or null when it threw or does not exist; counted and logged as any call.
     */
    fun invokeOn(target: Any, name: String, vararg args: Any?): Any? = call(0, 0, "${target.javaClass.simpleName}.$name") {
        val method = target.javaClass.methods.firstOrNull { m ->
            m.name == name && m.parameterTypes.size == args.size && m.parameterTypes.indices.all { matches(m.parameterTypes[it], args[it]) }
        } ?: throw NoSuchMethodException("${target.javaClass.name}.$name/${args.size}")
        method.invoke(target, *args) ?: Unit
    }

    /**
     * A feature id by its SDK name as the firmware's catalog lists it: `Statistic.STATISTIC_BATTERY_HEALTHY_INDEX`
     * (nested table and field) or a top-level name. Null when this firmware has no such field. Pure reflection.
     */
    override fun fid(symbol: String): Int? = constant(IDS, symbol)

    /** A device type by its SDK name: `STATISTIC` for BYDAutoConstants.BYDAUTO_DEVICE_STATISTIC. */
    override fun deviceType(name: String): Int? = constant(CONSTANTS, "BYDAUTO_DEVICE_$name")

    /** Any static int under `android.hardware.bydauto`: `instrument.BYDAutoInstrumentDevice.SOME_VALUE`. */
    fun staticInt(className: String, field: String): Int? = constant("$PKG.$className", field, nested = false)

    /** One line for diagnostics and the periodic log. */
    fun summary(): String = "BYD SDK: ${state.name.lowercase()}, ${answers.get()} answers, ${refusals.get()} refused, " +
        "${failures.get()} failed"

    private fun constant(root: String, symbol: String, nested: Boolean = true): Int? {
        val key = "$root/$symbol"
        constants[key]?.let { return it }
        if (key in missingConstants) return null
        val table = if (nested) symbol.substringBeforeLast('.', "") else ""
        val name = if (nested) symbol.substringAfterLast('.') else symbol
        val value = runCatching {
            Class.forName(if (table.isEmpty()) root else "$root\$$table").getField(name).getInt(null)
        }.getOrNull()
        if (value == null) missingConstants += key else constants[key] = value
        return value
    }

    private fun matches(type: Class<*>, arg: Any?): Boolean = when {
        arg == null -> !type.isPrimitive
        type == Int::class.javaPrimitiveType -> arg is Int
        type == Boolean::class.javaPrimitiveType -> arg is Boolean
        type == Long::class.javaPrimitiveType -> arg is Long
        type == Double::class.javaPrimitiveType -> arg is Double
        type == Float::class.javaPrimitiveType -> arg is Float
        else -> type.isInstance(arg)
    }

    private fun invoke(name: String, vararg args: Any): Any? {
        val target = manager ?: error("no manager")
        val method = methods.getOrPut(name) {
            target.javaClass.methods.firstOrNull { m ->
                m.name == name && m.parameterTypes.size == args.size && m.parameterTypes.indices.all { matches(m.parameterTypes[it], args[it]) }
            } ?: throw NoSuchMethodException("BYDAutoDeviceManager.$name/${args.size}")
        }
        return method.invoke(target, *args)
    }

    @Synchronized
    private fun open(): Boolean {
        if (state == State.REFUSED || state == State.BROKEN) {
            if (SystemClock.elapsedRealtime() < retryAt) return false
            if (retries.incrementAndGet() <= RETRIES_LOGGED) log("trying the SDK again after ${state.name.lowercase()}")
            state = State.UNTRIED
            refusedInARow.set(0); failedInARow.set(0); errorsLogged.set(0)
        }
        if (manager != null) return true
        if (state != State.UNTRIED) return false
        val context = base ?: return false
        val managerClass = try {
            Class.forName(MANAGER)
        } catch (_: ClassNotFoundException) {
            state = State.MISSING
            Log.i(TAG, "no BYD SDK on this head unit")
            return false
        }
        return try {
            val wrapped = PermissionContext(context)
            manager = managerClass.getMethod("getInstance", Context::class.java).invoke(null, wrapped)
                ?: error("getInstance returned null")
            permissionContext = wrapped
            log("SDK opened in this process")
            true
        } catch (error: Throwable) {
            val cause = cause(error)
            giveUp(if (cause is SecurityException) State.REFUSED else State.BROKEN, "SDK could not open: ${describe(cause)}")
            false
        }
    }

    private inline fun <T : Any> call(device: Int, fid: Int, what: String? = null, read: () -> T?): T? {
        if (!open()) return null
        val value = try {
            read()
        } catch (error: Throwable) {
            failed(device, fid, cause(error), what)
            return null
        }
        if (value == null) {
            failed(device, fid, null, what)
            return null
        }
        answered(device, fid, value, what)
        return value
    }

    private fun answered(device: Int, fid: Int, value: Any, what: String?) {
        answers.incrementAndGet()
        refusedInARow.set(0)
        failedInARow.set(0)
        val label = what ?: "$device/${hex(fid)}"
        if (state != State.READY && becomeReady()) {
            log("car data comes from the SDK in this process; first answer $label = ${shown(value)}")
        } else if (loggedAddresses.size < FIRST_ANSWERS_LOGGED && loggedAddresses.add(key(device, fid, what))) {
            log("first answer $label = ${shown(value)}")
        }
        val now = SystemClock.elapsedRealtime()
        if (now >= summaryAt) {
            summaryAt = now + SUMMARY_EVERY_MILLIS
            if (answers.get() > 1) log(summary())
        }
    }

    private fun failed(device: Int, fid: Int, cause: Throwable?, what: String?) {
        val label = what ?: "$device/${hex(fid)}"
        if (cause is SecurityException) {
            refusals.incrementAndGet()
            failedInARow.set(0)
            // After answers, a refusal is one device or method the service guards; only that call fails. A device or
            // method call (what != null) never ends the reads: the lamp's or the call card's device may be guarded alone.
            if (what == null && refusedInARow.incrementAndGet() >= REFUSALS_TO_STOP && state == State.UNTRIED) {
                giveUp(State.REFUSED, "autoservice refused this app $REFUSALS_TO_STOP times in a row (last $label: ${describe(cause)})")
            } else if (errorsLogged.getAndIncrement() < ERRORS_LOGGED) {
                log("refused $label: ${describe(cause)}")
            }
            return
        }
        failures.incrementAndGet()
        refusedInARow.set(0)
        if (errorsLogged.getAndIncrement() < ERRORS_LOGGED) log("no answer for $label${cause?.let { ": ${describe(it)}" } ?: " (no value)"}")
        if (what == null && failedInARow.incrementAndGet() >= FAILURES_TO_STOP && state == State.UNTRIED) {
            giveUp(State.BROKEN, "no answer $FAILURES_TO_STOP times in a row and none before")
        }
    }

    @Synchronized
    private fun becomeReady(): Boolean {
        if (state == State.READY) return false
        state = State.READY
        return true
    }

    /** UNTRIED to [to] under open()'s lock, so an answer on another thread (READY) is never overwritten. */
    @Synchronized
    private fun giveUp(to: State, why: String) {
        if (state != State.UNTRIED) return
        state = to
        val wait = if (to == State.REFUSED) REFUSED_RETRY_MILLIS else BROKEN_RETRY_MILLIS
        retryAt = SystemClock.elapsedRealtime() + wait
        if (retries.get() < RETRIES_LOGGED) log("$why; no car data, trying again in ${wait / 1000} s")
    }

    private fun log(message: String) {
        Log.i(TAG, message)
        logSink?.let { runCatching { it(message) } }
    }

    private fun cause(error: Throwable): Throwable = (error as? InvocationTargetException)?.targetException ?: error
    private fun key(device: Int, fid: Int, what: String?) = what?.hashCode()?.toLong()?.or(1L shl 62) ?: ((device.toLong() shl 32) or (fid.toLong() and 0xffffffffL))
    private fun hex(value: Int) = "0x%08x".format(java.util.Locale.ROOT, value)
    private fun shown(value: Any) = when (value) { is ByteArray -> "${value.size} bytes"; Unit -> "done"; else -> value.toString() }
    private fun describe(error: Throwable) = error.javaClass.simpleName + (error.message?.let { ": ${it.take(160)}" } ?: "")

    /** For tests: back to a fresh process. */
    fun resetForTest() {
        state = State.UNTRIED
        base = null
        permissionContext = null
        manager = null
        methods.clear(); devices.clear()
        answers.set(0); refusals.set(0); failures.set(0); refusedInARow.set(0); failedInARow.set(0); errorsLogged.set(0)
        loggedAddresses.clear(); constants.clear(); missingConstants.clear()
        summaryAt = 0L
        retryAt = 0L
        retries.set(0)
        logSink = null
    }

    /**
     * The context the SDK is handed. DiLink 3's SDK asks it whether the caller holds `android.permission.BYDAUTO_*`
     * before it calls autoservice; this one says yes to those and passes every other question to the app's own
     * context. [getApplicationContext] returns itself so the SDK cannot step around it.
     */
    class PermissionContext(base: Context) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this

        override fun checkCallingOrSelfPermission(permission: String): Int =
            if (byd(permission)) PackageManager.PERMISSION_GRANTED else super.checkCallingOrSelfPermission(permission)

        override fun checkSelfPermission(permission: String): Int =
            if (byd(permission)) PackageManager.PERMISSION_GRANTED else super.checkSelfPermission(permission)

        override fun checkCallingPermission(permission: String): Int =
            if (byd(permission)) PackageManager.PERMISSION_GRANTED else super.checkCallingPermission(permission)

        override fun checkPermission(permission: String, pid: Int, uid: Int): Int =
            if (byd(permission)) PackageManager.PERMISSION_GRANTED else super.checkPermission(permission, pid, uid)

        override fun enforceCallingOrSelfPermission(permission: String, message: String?) {
            if (!byd(permission)) super.enforceCallingOrSelfPermission(permission, message)
        }

        override fun enforceCallingPermission(permission: String, message: String?) {
            if (!byd(permission)) super.enforceCallingPermission(permission, message)
        }

        override fun enforcePermission(permission: String, pid: Int, uid: Int, message: String?) {
            if (!byd(permission)) super.enforcePermission(permission, pid, uid, message)
        }

        companion object {
            fun byd(permission: String?): Boolean = permission?.startsWith(PERMISSION_PREFIX) == true
        }
    }
}
