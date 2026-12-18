package com.andrerinas.openheadunit.connection

import android.annotation.SuppressLint
import android.bluetooth.BluetoothServerSocket
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.BluetoothHelper
import java.io.Closeable

/**
 * CarLink: the Android Auto listener, opened before the service that serves it is up.
 *
 * The phone looks for the Android Auto record about 0.9 s after a session's channel closes, and again only
 * 5 s later. A restart opened its listener 37 ms after that first look and lost the 5 s (Tang and S24,
 * 2026-12-18). Bluetooth holds a phone that connects here until [NativeAaHandshakeManager] accepts it.
 */
object AaListenerHandover {
    private const val HOLD_MILLIS = 10_000L
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val slot = HandoverSlot<BluetoothServerSocket> { main.postDelayed(it, HOLD_MILLIS) }

    @SuppressLint("MissingPermission") // A refusal is caught: the manager opens its own listener then.
    fun open(context: Context) {
        if (ExternalBtTransportPolicy.routeFor(context) != ExternalBtTransportPolicy.Route.NORMAL) return
        val opened = try {
            slot.open {
                BluetoothHelper.getBluetoothAdapter(context)?.takeIf { it.isEnabled }
                    ?.listenUsingRfcommWithServiceRecord("AA BT Listener", NativeAaHandshakeManager.AA_UUID)
            }
        } catch (e: Exception) {
            AppLog.w("NativeAA: could not open the listener early: ${e.message}")
            false
        }
        if (opened) AppLog.i("NativeAA: listener open early, before the service that serves it.")
    }

    /** The early listener, now the caller's to serve and close; null when there is none. */
    fun take(): BluetoothServerSocket? = slot.take()

    fun close() = slot.close()
}

/** Holds one [T] until it is taken, closed, or [expireLater] runs what it was given. */
internal class HandoverSlot<T : Closeable>(private val expireLater: (Runnable) -> Unit) {
    private var held: T? = null

    /** True when [create] gave a new one; one already held stays. */
    @Synchronized
    fun open(create: () -> T?): Boolean {
        if (held != null) return false
        val made = create() ?: return false
        held = made
        expireLater(Runnable { closeIf(made) })
        return true
    }

    @Synchronized
    fun take(): T? = held.also { held = null }

    @Synchronized
    fun close() {
        held?.let { closeIf(it) }
    }

    @Synchronized
    private fun closeIf(made: T) {
        if (held !== made) return
        held = null
        try { made.close() } catch (e: Exception) {}
    }
}
