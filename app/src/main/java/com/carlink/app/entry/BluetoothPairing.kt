package com.carlink.app.entry

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log

/**
 * The car's own Bluetooth screen, where a phone is paired. A BYD can answer Android's standard action with a page
 * that only says "not supported" (vendor/diplay/docs/BYD_SETTINGS_ENTRY_POINTS.md), and starting that page reports
 * success, so BYD's screen is tried first; everywhere else it does not exist and Android's opens.
 */
object BluetoothPairing {
    private val BYD = ComponentName("com.byd.btsetting", "com.byd.btsetting.BluetoothManagerDialog")

    fun intents(): List<Intent> = listOf(Intent().setComponent(BYD), Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        .map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    /** Opens the first screen this stereo has; false when it has none. */
    fun open(context: Context, start: (Intent) -> Unit = context.applicationContext::startActivity): Boolean =
        intents().any { intent ->
            runCatching { start(intent) }.onFailure { Log.i("CarLink", "Bluetooth screen not available: ${intent.component ?: intent.action}") }.isSuccess
        }
}
