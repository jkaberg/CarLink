package com.carlink.core.connection.aa

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.HostIntegration.PhoneCall
import com.andrerinas.openheadunit.aap.AapProjectionActivity
import com.carlink.core.connection.IdleCallButton
import com.shilapi.xcertplay.hud.CarPlayCallKeyPolicy

/**
 * ":aa": a BYD wheel's answer and hang-up buttons during an Android Auto call. The car's own hands-free
 * link to the same phone normally acts on them, so CarLink sends the key to the phone only when the call
 * has not changed a moment later: acting at once could hang up twice, and drop a second call.
 * The codes and the hang-up broadcast are DiPlay's findings ([CarPlayCallKeyPolicy]).
 */
object AaCallKeys {
    private const val TAG = "CarLink-CallKeys"
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var installed = false
    private lateinit var app: Context
    private val policy = AaCallKeyPolicy(
        later = { action -> handler.postDelayed(action, AaCallKeyPolicy.WAIT_MILLIS) },
        press = { key ->
            Log.i(TAG, "the car left the call as it was; key $key to the phone")
            val comm = App.provide(app).commManager
            comm.sendKey(key, true, null, "call-key")
            comm.sendKey(key, false, null, "call-key")
        },
        assistant = { Log.i(TAG, "no call: the assistant"); App.provide(app).commManager.sendToggleVoiceAssistant() },
        idle = IdleCallButton({ IdleCallButton.carHasCall(app) }),
        // BYD opens its own phone app on the call button, unless the helper stops it (BydPhoneAppGate).
        comeBack = {
            runCatching {
                app.startActivity(AapProjectionActivity.intent(app)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
        },
    )

    /** Per session, on a BYD only. Main thread. */
    internal fun start(context: Context) {
        app = context.applicationContext
        policy.active = true
        if (installed) return
        installed = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) =
                policy.onHangUp(intent.getIntExtra(CarPlayCallKeyPolicy.EXTRA_KEYCODE, -1))
        }
        // From BYD's window manager, so exported; only a sender with DUMP (the system, the shell) is heard.
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(app, receiver, IntentFilter(CarPlayCallKeyPolicy.ACTION_BYD_HANG_UP),
                android.Manifest.permission.DUMP, null, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        }.onFailure { Log.w(TAG, "hang-up broadcast unavailable", it) }
    }

    internal fun stop() { policy.active = false; policy.onCalls(emptyList()) }

    internal fun onCalls(calls: List<PhoneCall>) = policy.onCalls(calls)

    /** True when the key belongs to a call and must not go anywhere else. */
    fun onKey(event: KeyEvent): Boolean = policy.onKey(event.keyCode, event.action == KeyEvent.ACTION_DOWN)
}

/** [AaCallKeys]'s decisions. */
internal class AaCallKeyPolicy(
    private val later: (() -> Unit) -> Unit,
    private val press: (Int) -> Unit,
    private val assistant: () -> Unit,
    private val idle: IdleCallButton,
    private val comeBack: () -> Unit,
) {
    @Volatile var active = false
    @Volatile private var calls: List<Pair<PhoneCall.State, String>> = emptyList()

    fun onCalls(now: List<PhoneCall>) {
        if (now.isNotEmpty() || calls.isNotEmpty()) idle.onCall()
        calls = now.map { it.state to it.name.ifEmpty { it.number } }
    }

    fun onKey(keyCode: Int, down: Boolean): Boolean {
        if (!active || keyCode != CarPlayCallKeyPolicy.KEYCODE_BYD_DIAL_ANSWER) return false
        val before = calls
        if (!down && before.isEmpty() && idle.opensAssistant()) assistant()
        if (!down) later {
            if (before == calls && before.any { it.first == PhoneCall.State.RINGING }) press(KeyEvent.KEYCODE_CALL)
            if (active) comeBack()
        }
        return true
    }

    fun onHangUp(keyCode: Int) {
        val before = calls
        if (!active || before.isEmpty() ||
            (keyCode != CarPlayCallKeyPolicy.KEYCODE_BYD_HANG_UP && keyCode != CarPlayCallKeyPolicy.KEYCODE_BYD_MULTIPLEXING)) return
        later { if (active && before == calls) press(KeyEvent.KEYCODE_ENDCALL) }
    }

    companion object {
        /** The phone repeats its calls every second, so a change made by the car is known by then. */
        const val WAIT_MILLIS = 1_500L
    }
}
