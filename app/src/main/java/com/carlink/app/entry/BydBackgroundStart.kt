package com.carlink.app.entry

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * BYD's own "Background start disabled" list (DiLink 3 Tang, 2026-12-18). An app on it is not started by the
 * car turning on or by a phone's Bluetooth, and every install or update puts the app back on it. No app can
 * read or change the list (BYD's own signature only), so CarLink opens it once per install and cannot tell what the driver chose.
 * Off the list is not enough with the ignition off: BYD then refuses every background start (WheelKeyServiceWatch).
 */
object BydBackgroundStart {
    const val PACKAGE = "com.byd.appstartmanagement"
    private const val PREFS = "carlink"
    private const val KEY_OPENED = "byd_background_start_install"

    fun intent(): Intent = Intent().setComponent(ComponentName(PACKAGE, "$PACKAGE.frame.AppStartManagement"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Whether this car has the list. */
    fun present(context: Context): Boolean =
        runCatching { context.packageManager.resolveActivity(intent(), 0) != null }.getOrDefault(false)

    /** Whether Home still has to point at the list for this install of CarLink. */
    fun reminderDue(context: Context): Boolean =
        present(context) && due(prefs(context).getLong(KEY_OPENED, 0), installedAt(context))

    internal fun due(openedFor: Long, installedAt: Long): Boolean = installedAt != 0L && openedFor != installedAt

    /** The driver saw the list or chose Not now: quiet until the next install. */
    fun reminderDone(context: Context) = prefs(context).edit().putLong(KEY_OPENED, installedAt(context)).apply()

    fun open(context: Context) {
        reminderDone(context)
        runCatching { context.startActivity(intent()) }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun installedAt(context: Context): Long =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0)
}
