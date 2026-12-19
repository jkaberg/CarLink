package com.carlink.core.connection

import android.net.wifi.WifiInfo
import android.os.IBinder
import java.lang.reflect.InvocationTargetException

/**
 * Runs under the head unit's adb shell through app_process, not in CarLink ([HomeWifiPause]).
 * `pause` switches Android's Wi-Fi auto-join off, and with it its searches for networks, and takes the
 * scan permission from [SCANNERS]; `pause leave` also leaves the joined network. `resume <id> unblock`
 * undoes it and joins that network again. No saved network is changed. A restart of the stereo
 * switches auto-join on by itself, but not the scan permission. Prints
 * `CARLINK_WIFI|OK|<network id>|<blocked or unchanged>` or `CARLINK_WIFI|ERROR|<exception>`, never
 * a network's name.
 *
 * Not `disableNetwork`: BYD's DiLink 3 firmware enables the network again within 0.1 s and the
 * next scan joins it (Tang, 2026-12-18).
 */
object HomeWifiPauseTool {
    private const val CALLER = "com.android.shell"

    /** Apps that make the car search by themselves: BYD's network location service, every 20 s while on no Wi-Fi. */
    val SCANNERS = listOf("com.baidu.map.location")

    @JvmStatic
    fun main(args: Array<String>) {
        val answer = runCatching {
            val wifi = service()
            when (args.firstOrNull()) {
                "pause" -> pause(wifi, leave = args.getOrNull(1) == "leave")
                "resume" -> resume(wifi, args.getOrNull(1)?.toIntOrNull() ?: HomeWifiPause.NO_NETWORK, args.getOrNull(2) == "unblock")
                else -> error("unknown command")
            }
        }.fold({ "OK|$it" }, { e ->
            "ERROR|" + ((e as? InvocationTargetException)?.targetException ?: e).javaClass.simpleName
        })
        println("${HomeWifiPause.HEADER}|$answer")
    }

    private fun pause(wifi: Any, leave: Boolean): String {
        val joined = if (leave) (wifi.javaClass.getMethod("getConnectionInfo", String::class.java).invoke(wifi, CALLER) as WifiInfo).networkId else -1
        autoJoin(wifi, false)
        if (joined >= 0) try {
            wifi.javaClass.getMethod("disconnect", String::class.java).invoke(wifi, CALLER)
        } catch (e: Throwable) {
            autoJoin(wifi, true)
            throw e
        }
        // Only one that was allowed: a choice the driver made elsewhere is not undone by `resume`.
        val blocked = SCANNERS.filter { "WIFI_SCAN: allow" in appops("get", it) || "No operations" in appops("get", it) }
            .onEach { appops("set", it, "ignore") }
        return "${if (joined >= 0) joined else HomeWifiPause.STAYED}|${if (blocked.isEmpty()) "unchanged" else "blocked"}"
    }

    private fun resume(wifi: Any, id: Int, unblock: Boolean): String {
        if (unblock) SCANNERS.forEach { appops("set", it, "allow") }
        autoJoin(wifi, true)
        if (id == HomeWifiPause.STAYED) return "$id|unchanged"
        // Without an id (CarLink died before it was stored) the next scan joins a saved network.
        if (id >= 0) {
            wifi.javaClass.getMethod("enableNetwork", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, String::class.java)
                .invoke(wifi, id, true, CALLER)
        } else {
            wifi.javaClass.getMethod("reconnect", String::class.java).invoke(wifi, CALLER)
        }
        return "$id|unchanged"
    }

    /** Android's own `appops` command; "" when it is missing or the app is not installed. */
    private fun appops(action: String, app: String, vararg mode: String): String = runCatching {
        val run = ProcessBuilder(listOf("appops", action, app, "WIFI_SCAN") + mode).redirectErrorStream(true).start()
        run.inputStream.bufferedReader().readText().also { run.waitFor() }
    }.getOrDefault("")

    private fun autoJoin(wifi: Any, on: Boolean) {
        wifi.javaClass.getMethod("enableWifiConnectivityManager", Boolean::class.javaPrimitiveType).invoke(wifi, on)
    }

    private fun service(): Any {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "wifi") as IBinder
        return Class.forName("android.net.wifi.IWifiManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
    }
}
