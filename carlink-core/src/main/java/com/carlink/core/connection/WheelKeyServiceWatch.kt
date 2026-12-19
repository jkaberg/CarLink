package com.carlink.core.connection

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.carlink.core.settings.VehicleProfile
import com.carlink.core.diagnostics.EventLog
import com.shilapi.xcertplay.WheelKeyService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Brings the wheel-button service back on a BYD when the car is in use again.
 *
 * DiLink 3 refuses every background start while the ignition is off, also for an app its "Background start
 * disabled" list allows (ActivityManagerService.isAccOff, Tang 2026-12-19). Android asks once and does not ask
 * again, so a service lost in a parked car stayed away until the CarPlay screen opened, and with Android Auto
 * it never came back.
 *
 * [ACTION_ACC_ON] is BYD's own signal by name, not yet seen on a car, so it is never the only trigger: the screen
 * waking, Home and a connected phone each try too. [WheelKeyService.restoreIfNeeded] does nothing when the
 * service runs or no setting needs it, and tries for about 90 s otherwise. Main process, main thread.
 */
internal class WheelKeyServiceWatch(
    private val onByd: () -> Boolean,
    private val restore: () -> Unit,
    private val log: (String) -> Unit,
) {
    fun check(reason: String) {
        if (!onByd()) return
        if (reason == ACTION_ACC_ON) log("BYD: ignition on")
        restore()
    }

    fun listen(app: Context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = check(intent.action.orEmpty())
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(ACTION_ACC_ON) }
        // Exported: BYD's signal comes from another app. A faked one only does what opening Home does.
        runCatching { ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED) }
    }

    companion object {
        const val ACTION_ACC_ON = "com.byd.action.ACC_ON"

        fun install(context: Context, state: StateFlow<SessionState>): WheelKeyServiceWatch {
            val app = context.applicationContext
            val watch = WheelKeyServiceWatch(
                onByd = { Connection.vehicleProfile(app) == VehicleProfile.BYD_DILINK },
                restore = { WheelKeyService.restoreIfNeeded(app) },
                log = { EventLog.add("CarLink", it) },
            )
            watch.listen(app)
            CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
                state.map { (it as? SessionState.Active)?.phase == SessionState.Phase.Connected }.distinctUntilChanged()
                    .collect { if (it) watch.check("connected") }
            }
            return watch
        }
    }
}
