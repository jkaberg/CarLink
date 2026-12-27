package com.shilapi.xcertplay.hud

import android.content.Context
import com.carlink.byd.BydCar // CarLink
import com.carlink.byd.BydCarApi // CarLink

/**
 * Whether the car is in P, read through the BYD SDK in this process (CarLink). The id is BYD SDK 1.0.5's
 * gearbox device: 1 P, 2 R, 3 N, 4 D.
 */
internal object BydParkedState {
    private const val PARK = 1

    internal var car: BydCarApi = BydCar // CarLink: a fake in tests

    /** Why the latest [parked] read returned null; null after a read that worked. */
    @Volatile var lastUnreadable: GearUnreadable? = null
        private set

    /** Null when the gear cannot be read (no BYD SDK, or another car). Blocking. */
    fun parked(context: Context): Boolean? {
        val code = BydWheelSpeed.gearCode(context, car) // CarLink: + DiLink 5's TS car adapter
        return parked(code).also { parked ->
            lastUnreadable = if (parked != null) null else GearUnreadable(answered = code != null)
        }
    }

    fun parked(code: Int?): Boolean? = code?.takeIf { it in 1..6 }?.let { it == PARK }
}

/**
 * Why the car's gear could not be read (#1180): whether the car answered at the latest try. Video while
 * parked stays off while the gear is unreadable.
 */
data class GearUnreadable(val answered: Boolean) {
    /** For the report. */
    val report: String get() = if (answered) "car=unreadable" else "car=no-data"
}
