package com.ts.lib.caradapter

import android.content.Context

/** A stand-in for DiLink 5's TS car adapter, with the getters TsCarAdapter reads. Tests only. */
class CarAdapterManager private constructor() {
    fun connect() { connects++ }
    fun isCarServiceBound(): Boolean = bound
    fun getCarAdapterManager(name: String): Any? = when (name) {
        "sensor" -> Sensor
        "body" -> Body
        "general" -> General
        else -> null
    }

    object Sensor { fun getCurrentSpeed(): Float = speed }
    object Body { fun getShiftMode(): Int = shift }
    object General {
        fun getElecPercentageValue(): Float = soc
        fun getEvRemainingBatteryPower(): Float = kwh
        fun getMileageUnit(): Int = mileageUnit
        fun getTotalElecConPhmValue(): Float = consumption
        fun getElecConsUnit(): Int = 0
    }

    companion object {
        @JvmStatic fun getInstance(context: Context): CarAdapterManager = instance
        private val instance = CarAdapterManager()
        @JvmStatic var bound = false
        @JvmStatic var connects = 0
        @JvmStatic var speed = 0f
        @JvmStatic var shift = 1
        @JvmStatic var soc = 0f
        @JvmStatic var kwh = 0f
        @JvmStatic var mileageUnit = 0
        @JvmStatic var consumption = 15f

        fun reset() {
            bound = false; connects = 0; speed = 0f; shift = 1; soc = 0f; kwh = 0f; mileageUnit = 0; consumption = 15f
        }
    }
}
