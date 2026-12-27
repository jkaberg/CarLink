package com.carlink.core.connection.aa

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.util.Log
import com.carlink.core.diagnostics.EventLog
import com.carlink.core.ev.ConsumptionLearner
import com.carlink.core.ev.DriveFactor
import com.carlink.core.ev.EvCapacity
import com.carlink.core.ev.EvCarModel
import com.carlink.core.ev.EvReading
import com.carlink.core.ev.RoadFactor
import com.carlink.core.settings.UnifiedSettings
import com.carlink.core.settings.VehicleProfile
import java.util.Locale

/**
 * Main process: the car's battery for an Android Auto session (issue #115,
 * design/EV_ROUTING_ANDROID_AUTO.md). [startExtras] tells ":aa" whether to announce an EV (a known
 * pack, not a live reading, so a slow ADB read never decides the session); [start] then reads
 * DiPlay's BYD battery cache every [POLL_MILLIS] and hands each new reading to [send] as a
 * [AaProtocol.COMMAND_BATTERY]. [stop] comes before the session's stop command: a battery broadcast
 * after it would start ":aa" again with no engine.
 */
internal class EvBatteryFeed(
    context: Context,
    private val settings: () -> UnifiedSettings,
    private val vehicleProfile: () -> VehicleProfile,
    /** One reading, or null while none is at hand. Starts the car's reader on first use. */
    private val read: () -> EvReading? = defaultReader(context.applicationContext),
    private val lowPercent: () -> Int = { com.shilapi.xcertplay.hud.BydOutputSettings.lowChargePercent(context.applicationContext) },
    private val handler: Handler = Handler(Looper.getMainLooper()),
    private val wallClock: () -> Long = System::currentTimeMillis,
    /** Starts GPS speed and height for [learner] and returns how to stop them. */
    private val gps: ((Long, Double?, Double?) -> Unit) -> () -> Unit = { to -> passiveGps(context.applicationContext, to) },
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var send: ((Intent.() -> Unit) -> Unit)? = null
    private var learner: ConsumptionLearner? = null
    private var stopGps: (() -> Unit)? = null
    /** What Maps was last told ([worthSending]). */
    private var announcedFactor = 1f
    /** Both held for the session: the saved pack estimate moves a little with every reading, which would look like energy used. */
    private var packWh: Long? = null
    private var learning: AaVehicleEnergy.Capability? = null
    private var lastOutsideC: Int? = null
    private var lastFactor = 1.0

    /** The switch is on and the car is a BYD: only then is the car's reader ever started. */
    private fun enabled(): Boolean =
        debugReading != null || (settings().shareBattery && vehicleProfile() == VehicleProfile.BYD_DILINK)

    /** What this session announces, or null (switch off, not BYD, or no pack known yet). */
    fun capability(): AaVehicleEnergy.Capability? {
        val s = settings()
        if (!enabled()) return null
        val capacity = EvCapacity.forModel(s.evModel, learnedCapacityWh(), savedSoh()) ?: run {
            Log.i(TAG, "battery shared, but the pack size is not known yet: learning it this session (or choose the car model)")
            return null
        }
        return AaVehicleEnergy.Capability(capacity, s.evModel, s.chargingPlugs.androidAuto, lowPercent())
    }

    /** Extras for every start command (USB, wireless, Self Mode). Also starts the car's reader. */
    fun startExtras(): Intent.() -> Unit {
        val ev = capability()
        val now = if (enabled()) readAndLearn() else null
        if (ev != null) announcedFactor = factorNow(ev.model, now?.outsideC ?: lastOutsideC).toFloat()
        val factor = announcedFactor
        return {
            if (ev != null) {
                putExtra(AaProtocol.EXTRA_EV_CAPACITY_WH, ev.capacityWh)
                putExtra(AaProtocol.EXTRA_EV_MODEL, ev.model.name)
                putExtra(AaProtocol.EXTRA_EV_PLUGS, ev.plugs)
                putExtra(AaProtocol.EXTRA_EV_LOW_PERCENT, ev.lowPercent)
                putExtra(AaProtocol.EXTRA_EV_ROAD_FACTOR, factor)
                now?.let { putReading(it) }
            }
        }
    }

    /** Polls while the session runs; [send] posts one command to ":aa". Main thread. */
    fun start(send: (Intent.() -> Unit) -> Unit) {
        stop()
        if (!enabled()) return
        this.send = send
        capability()?.let { ev ->
            packWh = learnedCapacityWh()
            learning = ev
            learner = ConsumptionLearner(ev.model.profileFor(ev.capacityWh)).also { l -> stopGps = gps(l::gps) }
        }
        handler.post(poll)
    }

    /** The car's speed while the session runs ([AaMotionFeed]). Main thread. */
    fun onSpeed(at: Long, metersPerSecond: Double) { learner?.speed(at, metersPerSecond) }

    fun stop() {
        handler.removeCallbacks(poll)
        send = null
        stopGps?.let { runCatching(it) }
        stopGps = null
        learner = null
        learning = null
    }

    private val poll = object : Runnable {
        override fun run() {
            val to = send ?: return
            val now = readAndLearn()
            // Every poll, even unchanged: ":aa" sends only changes, but needs a fresh reading to keep sending.
            if (now != null) {
                learnConsumption(now)
                val factor = announcedFactor
                to { putReading(now); putExtra(AaProtocol.EXTRA_EV_ROAD_FACTOR, factor) }
            }
            handler.postDelayed(this, POLL_MILLIS)
        }
    }

    private fun readAndLearn(): EvReading? {
        val now = debugReading?.copy(takenAtMillis = SystemClock.elapsedRealtime()) ?: runCatching(read).getOrNull() ?: return null
        val learned = learnedCapacityWh()
        EvCapacity.learn(learned, now)?.takeIf { it != learned }?.let { prefs.edit().putLong(KEY_LEARNED_WH, it).apply() }
        now.outsideC?.let { lastOutsideC = it }
        // Kept for the next start: the capacity is decided before this session's first reading.
        now.sohPercent?.takeIf { it != savedSoh() }?.let { prefs.edit().putInt(KEY_SOH, it).apply() }
        return now
    }

    /**
     * The energy is in Maps' units ([EvReading.energyWh]): the car's own kWh count finer than its %, so they
     * are scaled to the announced pack when the car gives them.
     */
    private fun learnConsumption(now: EvReading) {
        val ev = learning ?: return
        val pack = packWh
        val remaining = now.remainingWh
        val fine = if (remaining != null && pack != null) ev.capacityWh.toDouble() / pack else null
        val energy = if (fine != null) remaining!! * fine else now.energyWh(ev.capacityWh).toDouble()
        val step = if (fine != null) KWH_STEP_WH * fine else ev.capacityWh / 100.0
        val stretch = learner?.battery(now.takenAtMillis, energy, step, now.charging, now.outsideC?.toFloat()) ?: return
        // Read back each time: "Reset learned" may have cleared it meanwhile.
        val key = KEY_ROAD + ev.model.name + if (cold(now.outsideC)) COLD else ""
        val long = RoadFactor.decode(prefs.getString(key, null)).add(stretch)
        val drive = (savedDrive(ev.model) ?: DriveFactor(longFactor(ev.model, now.outsideC))).add(stretch)
        prefs.edit().putString(key, long.encode()).putString(KEY_DRIVE, drive.encode())
            .putString(KEY_DRIVE_MODEL, ev.model.name).putLong(KEY_DRIVE_AT, wallClock()).apply()
        val factor = drive.value()
        val send = worthSending(ev, now.outsideC, factor, steady = kotlin.math.abs(factor - lastFactor) < STEADY)
        lastFactor = factor
        if (send) announcedFactor = factor.toFloat()
        EventLog.add(TAG, String.format(Locale.ROOT,
            "consumption: %.1f km at %.0f km/h, %.2f kWh, climb %s m, %.0f °C: road load %.2f of the model; now %.2f, learned %.2f after %d%s",
            stretch.km, stretch.kmh, stretch.usedWh / 1000, stretch.climbM?.let { "%.0f".format(Locale.ROOT, it) } ?: "?", stretch.outsideC,
            stretch.ratio, factor, longFactor(ev.model, now.outsideC), long.stretches, if (send) ", sent to Maps" else ""))
    }

    /**
     * Maps plans again when the road load moved by [REPLAN_A] or [REPLAN_C] (its own limits), perhaps against the
     * last one sent: small steps on the way to a large change could hide it. So a large change goes at once,
     * and a smaller one when it has settled, for the next time Maps asks its servers.
     */
    private fun worthSending(ev: AaVehicleEnergy.Capability, outsideC: Int?, factor: Double, steady: Boolean): Boolean {
        val road = com.carlink.core.ev.EnergyModel.roadLoad(ev.model.profileFor(ev.capacityWh), outsideC?.toFloat() ?: com.carlink.core.ev.EnergyModel.DEFAULT_OUTSIDE_C)
        val by = kotlin.math.abs(factor - announcedFactor)
        return by * road.roadLoadA >= REPLAN_A || by * road.roadLoadC >= REPLAN_C || (steady && by / announcedFactor >= SEND_CHANGE)
    }

    private fun cold(outsideC: Int?) = outsideC != null && outsideC < RoadFactor.COLD_BELOW_C

    private fun longFactor(model: EvCarModel, outsideC: Int?): Double = longFactor(prefs, model, cold(outsideC))

    /** Today's drive: a stop for coffee or a lost connection keeps it, another day does not. */
    private fun savedDrive(model: EvCarModel): DriveFactor? =
        if (prefs.getString(KEY_DRIVE_MODEL, null) == model.name && wallClock() - prefs.getLong(KEY_DRIVE_AT, 0L) in 0..DRIVE_KEPT_MILLIS)
            DriveFactor.decode(prefs.getString(KEY_DRIVE, null)) else null

    private fun factorNow(model: EvCarModel, outsideC: Int?) = savedDrive(model)?.value() ?: longFactor(model, outsideC)

    private fun learnedCapacityWh(): Long? = prefs.getLong(KEY_LEARNED_WH, 0L).takeIf { it > 0 }

    private fun savedSoh(): Int? = prefs.getInt(KEY_SOH, 0).takeIf { it >= EvCapacity.MIN_SOH }

    private fun Intent.putReading(r: EvReading) {
        putExtra(AaProtocol.EXTRA_BATTERY_PERCENT, r.percent)
        putExtra(AaProtocol.EXTRA_BATTERY_RANGE_KM, r.rangeKm)
        putExtra(AaProtocol.EXTRA_BATTERY_CHARGING, r.charging)
        putExtra(AaProtocol.EXTRA_BATTERY_TAKEN_AT, r.takenAtMillis)
        r.outsideC?.let { putExtra(AaProtocol.EXTRA_OUTSIDE_C, it) }
    }

    companion object {
        private const val TAG = "CarLink-EV"
        const val POLL_MILLIS = 10_000L
        private const val PREFS = "carlink_ev"
        private const val KEY_ROAD = "road_factor_"
        private const val COLD = "_cold"
        private const val KEY_DRIVE = "drive_factor"
        private const val KEY_DRIVE_MODEL = "drive_factor_model"
        private const val KEY_DRIVE_AT = "drive_factor_at"
        private const val DRIVE_KEPT_MILLIS = 6 * 3_600_000L
        private const val SEND_CHANGE = 0.03
        private const val STEADY = 0.015
        private const val REPLAN_A = 50f
        private const val REPLAN_C = 0.05f
        /** BYD's remaining energy moves in 0.1 kWh. */
        private const val KWH_STEP_WH = 100.0
        private const val KEY_LEARNED_WH = "learned_capacity_wh"
        private const val KEY_SOH = "soh_percent"

        private val debugReading: EvReading? get() = com.carlink.core.ev.EvDebugReading.reading

        /** The pack learned from the car so far (settings line), or null. */
        fun learnedCapacityWh(context: Context): Long? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LEARNED_WH, 0L).takeIf { it > 0 }

        /** The long memory; the cold one starts from the mild one until it has its own. */
        private fun longFactor(prefs: android.content.SharedPreferences, model: EvCarModel, cold: Boolean): Double {
            val prior = RoadFactor.priorKm(model)
            val mild = RoadFactor.decode(prefs.getString(KEY_ROAD + model.name, null)).value(prior)
            return if (cold) RoadFactor.decode(prefs.getString(KEY_ROAD + model.name + COLD, null)).value(prior, mild) else mild
        }

        /** "Reset learned": the consumption. The battery size stays: it corrects itself, and without it Automatic has no EV. */
        fun forgetConsumption(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.edit().apply { prefs.all.keys.filter { it.startsWith(KEY_ROAD) || it.startsWith(KEY_DRIVE) }.forEach(::remove) }.apply()
        }

        /** One line per car model with a learned consumption (Diagnostics export). */
        fun consumptionReasons(context: Context): List<String> {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return EvCarModel.entries.mapNotNull { model ->
                val n = listOf("", COLD).map { RoadFactor.decode(prefs.getString(KEY_ROAD + model.name + it, null)).stretches }
                if (n.sum() == 0) return@mapNotNull null
                String.format(Locale.ROOT, "Consumption for Google Maps, %s: road load %.2f of the model (%d stretches), under %d °C %.2f (%d)",
                    model.label, longFactor(prefs, model, false), n[0], RoadFactor.COLD_BELOW_C, longFactor(prefs, model, true), n[1])
            }
        }

        /** The fixes Android Auto's own GPS request already brings (it runs in ":aa"): no request of our own. */
        private fun passiveGps(app: Context, to: (Long, Double?, Double?) -> Unit): () -> Unit {
            val manager = app.getSystemService(LocationManager::class.java) ?: return {}
            val listener = object : LocationListener {
                override fun onLocationChanged(l: Location) {
                    if (l.provider != LocationManager.GPS_PROVIDER) return
                    to(l.elapsedRealtimeNanos / 1_000_000, l.speed.toDouble().takeIf { l.hasSpeed() }, l.altitude.takeIf { l.hasAltitude() })
                }
                // Abstract before Android 11: without them the call crashes there.
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
                @Deprecated("Deprecated in Java") override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
            }
            return try {
                manager.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper());
                { manager.removeUpdates(listener) }
            } catch (e: SecurityException) {
                Log.i(TAG, "no location permission: consumption is learned without the height");
                {}
            } catch (e: IllegalArgumentException) {
                Log.i(TAG, "no passive location: $e");
                {}
            }
        }

        private fun defaultReader(app: Context): () -> EvReading? {
            var provider: com.shilapi.xcertplay.transport.VehicleStatusProvider? = null
            var startedAt = 0L
            return {
                // batteryStatus() (re)starts the reader, which DiPlay stops after 2 idle minutes.
                val now = SystemClock.elapsedRealtime()
                if (provider == null || now - startedAt > 60_000L) {
                    com.carlink.core.ev.BydCarData.install()
                    provider = com.shilapi.xcertplay.hud.BydNavigationOutputs.batteryStatus(app)
                    startedAt = now
                }
                provider?.snapshot()?.let {
                    // Stamped with the time DiPlay read the car (the hook runs right after), not this poll.
                    val car = com.carlink.core.ev.BydCarData.latest
                    EvReading(it.batteryPercent, it.currentChargeWh, it.rangeKm, it.charging, car?.readAtMillis ?: now, car?.outsideC, car?.sohPercent)
                }
            }
        }
    }
}

/** For the settings screen: the car model's pack, or the learned one, in kWh text; null when neither. */
fun evCapacityText(context: Context, model: EvCarModel): String? =
    EvCapacity.forModel(model, EvBatteryFeed.learnedCapacityWh(context))?.let(EvCapacity::kwh)
