package com.andrerinas.openheadunit.hud

import android.content.Context
import android.util.Log
import com.carlink.byd.BydCar // CarLink: the SDK through :byd-sdk

/** Temporary HUD-test output using the installed factory SDK. */
internal class BydFactoryNavigationOutput(private val context: Context) {
    private var device: Any? = null
    private var disabled = false
    private var showing = false
    private var logged = false

    fun update(icon: Int, exit: Int, distance: Int) {
        if (disabled || !context.packageName.endsWith(".bydhudtest") && !context.packageName.endsWith(".hudtest")) return
        val turn = BydFactoryTurnCode.map(icon, exit) ?: run { clear(); return }
        if (distance !in 0..16777214) { clear(); return }
        try {
            // CarLink: built and called through BydCar (permission context, failures logged there).
            BydCar.install(context)
            val sdk = checkNotNull(device ?: BydCar.device("instrument.BYDAutoInstrumentDevice")) { "no instrument device" }
            device = sdk
            if (!showing) {
                checkResult("start", BydCar.invokeOn(sdk, "sendAutoNaviStatus", 2))
                showing = true
            }
            val ids = arrayOf("INSTRUMENT_FRONT_CROSSING_DISTANCE_SET", "INSTRUMENT_GUIDE_INFO_SIMPLE_SET", "INSTRUMENT_GUIDE_INFO_AND_ROAD_AHEAD_DISTANCE_SET")
                .map { checkNotNull(BydCar.fid("Instrument.$it")) { "no feature $it" } }.toIntArray()
            val valueClass = Class.forName("android.hardware.bydauto.BYDAutoEventValue")
            val value = valueClass.getConstructor().newInstance()
            valueClass.getField("intArrayValue").set(value, intArrayOf(distance, turn, turn))
            checkResult("guidance", BydCar.invokeOn(sdk, "set", ids, value))
            if (!logged) {
                Log.i(TAG, "Factory navigation accepted turn=$turn distance=$distance; visible HUD output unconfirmed")
                logged = true
            }
        } catch (error: Exception) {
            // If start succeeded but guidance failed, end our own navigation state once.
            clear()
            disabled = true
            Log.w(TAG, "Factory navigation disabled: ${error.javaClass.simpleName}: ${error.message}")
        }
    }

    fun clear() {
        if (!showing) return
        showing = false
        logged = false
        try {
            val sdk = device ?: return
            checkResult("end", BydCar.invokeOn(sdk, "sendAutoNaviStatus", 1)) // CarLink
            Log.i(TAG, "Factory navigation ended")
        } catch (error: Exception) {
            disabled = true
            Log.w(TAG, "Factory navigation cleanup failed: ${error.message}")
        }
    }

    private fun checkResult(operation: String, result: Any?) {
        check(result == 0) { "$operation returned $result" }
    }

    companion object { private const val TAG = "BYD-Factory-Navi" }
}
