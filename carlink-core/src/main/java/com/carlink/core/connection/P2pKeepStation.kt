package com.carlink.core.connection

import android.content.Context
import android.net.wifi.SupplicantState
import android.net.wifi.WifiManager

/** The head unit's own Wi-Fi (station) as experiment `p2p-keep-group` needs it: joined or not, and its frequency. Read only, never changed. */
data class P2pKeepStation(val connected: Boolean, val frequencyMhz: Int) {
    companion object {
        @Suppress("DEPRECATION") // connectionInfo needs no permission for this and exists on every API level.
        fun read(context: Context): P2pKeepStation = runCatching {
            val info = context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo
            val joined = info?.supplicantState == SupplicantState.COMPLETED && (info.frequency) > 0
            P2pKeepStation(joined, if (joined) info!!.frequency else 0)
        }.getOrDefault(P2pKeepStation(false, 0))
    }
}
