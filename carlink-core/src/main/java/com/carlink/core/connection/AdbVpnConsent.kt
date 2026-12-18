package com.carlink.core.connection

import android.content.Context
import android.net.VpnService
import com.carlink.core.diagnostics.EventLog
import com.shilapi.xcertplay.VpnPreConsent
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Wired CarPlay's VPN consent without Android's dialog: on a stereo whose own adbd (127.0.0.1:5555)
 * already trusts this device's key, DiPlay's [VpnPreConsent] allows the ACTIVATE_VPN app op (#604).
 * It never offers the key for approval, so nothing appears on screen. Where there is no adb, the
 * connection is refused at once and the caller falls back to the dialog.
 *
 * Tried once per process. [prewarm] starts the attempt when an iPhone is first seen on the cable
 * (off the main thread, no wait), so the pre-flight, which runs on the main thread ([SessionManager]
 * runs pre-flight there), finds the consent already granted; it joins the running attempt for at
 * most [BUDGET_MILLIS] once, and never waits for a later one.
 */
object AdbVpnConsent {
    private const val BUDGET_MILLIS = 1_000L
    private val tried = AtomicBoolean(false)
    private val running = AtomicReference<Thread?>(null)
    private val joined = AtomicBoolean(false)

    private fun grantOverAdb(app: Context) {
        EventLog.add("CarLink", "VPN consent over adb: ${VpnPreConsent.grant(app)}")
    }

    private fun isGranted(app: Context): Boolean =
        runCatching { VpnService.prepare(app) == null }.getOrDefault(false)

    /** Starts the silent adb attempt now if consent is missing and none was tried; returns at once. */
    fun prewarm(context: Context) {
        val app = context.applicationContext
        prewarm({ isGranted(app) }, tried, running) { grantOverAdb(app) }
    }

    /** True when wired CarPlay's VPN consent is granted, after one silent adb attempt if it was not. */
    fun ensure(context: Context): Boolean {
        val app = context.applicationContext
        return ensure({ isGranted(app) }, tried, BUDGET_MILLIS, running, joined) { grantOverAdb(app) }
    }

    /** Starts [grant] on its own thread once ([tried] unset) when [granted] is false. */
    internal fun prewarm(granted: () -> Boolean, tried: AtomicBoolean, running: AtomicReference<Thread?>, grant: () -> Unit) {
        if (granted()) return
        if (!tried.compareAndSet(false, true)) return
        running.set(thread(isDaemon = true, name = "carlink-vpn-adb") { runCatching(grant) })
    }

    /**
     * Runs [grant] on its own thread the first time ([tried] unset) consent is missing, and waits
     * for it at most [budgetMillis]; a late grant still lands and a later check sees it. An attempt
     * [prewarm] started is joined once, for the same budget; calls after that do not wait.
     */
    internal fun ensure(
        granted: () -> Boolean,
        tried: AtomicBoolean,
        budgetMillis: Long,
        running: AtomicReference<Thread?> = AtomicReference(null),
        joined: AtomicBoolean = AtomicBoolean(false),
        grant: () -> Unit,
    ): Boolean {
        if (granted()) return true
        prewarm(granted, tried, running, grant)
        val attempt = running.get() ?: return false
        if (joined.compareAndSet(false, true)) attempt.join(budgetMillis)
        return granted()
    }
}
