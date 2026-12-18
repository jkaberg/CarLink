package com.carlink.core.connection

import android.net.wifi.WifiInfo
import android.os.IBinder
import java.lang.reflect.InvocationTargetException

/**
 * Runs under the head unit's adb shell through app_process, not in CarLink ([HomeWifiPause]).
 * `pause` switches Android's Wi-Fi auto-join off and leaves the joined network; `resume <id>`
 * switches it on and joins that network again. No saved network is changed, and a restart of the
 * stereo switches auto-join on by itself. Prints `CARLINK_WIFI|OK|<network id>` or
 * `CARLINK_WIFI|ERROR|<exception>`, never a network's name.
 *
 * Not `disableNetwork`: BYD's DiLink 3 firmware enables the network again within 0.1 s and the
 * next scan joins it (Tang, 2026-12-18).
 */
object HomeWifiPauseTool {
    private const val CALLER = "com.android.shell"

    @JvmStatic
    fun main(args: Array<String>) {
        val answer = runCatching {
            val wifi = service()
            when (args.firstOrNull()) {
                "pause" -> pause(wifi)
                "resume" -> resume(wifi, args.getOrNull(1)?.toIntOrNull() ?: -1)
                else -> error("unknown command")
            }
        }.fold({ "OK|$it" }, { e ->
            "ERROR|" + ((e as? InvocationTargetException)?.targetException ?: e).javaClass.simpleName
        })
        println("${HomeWifiPause.HEADER}|$answer")
    }

    private fun pause(wifi: Any): Int {
        val id = (wifi.javaClass.getMethod("getConnectionInfo", String::class.java).invoke(wifi, CALLER) as WifiInfo).networkId
        check(id >= 0) { "not joined" }
        autoJoin(wifi, false)
        try {
            wifi.javaClass.getMethod("disconnect", String::class.java).invoke(wifi, CALLER)
        } catch (e: Throwable) {
            autoJoin(wifi, true)
            throw e
        }
        return id
    }

    private fun resume(wifi: Any, id: Int): Int {
        autoJoin(wifi, true)
        // Without an id (CarLink died before it was stored) the next scan joins a saved network.
        if (id >= 0) {
            wifi.javaClass.getMethod("enableNetwork", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, String::class.java)
                .invoke(wifi, id, true, CALLER)
        } else {
            wifi.javaClass.getMethod("reconnect", String::class.java).invoke(wifi, CALLER)
        }
        return id
    }

    private fun autoJoin(wifi: Any, on: Boolean) {
        wifi.javaClass.getMethod("enableWifiConnectivityManager", Boolean::class.javaPrimitiveType).invoke(wifi, on)
    }

    private fun service(): Any {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "wifi") as IBinder
        return Class.forName("android.net.wifi.IWifiManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
    }
}
