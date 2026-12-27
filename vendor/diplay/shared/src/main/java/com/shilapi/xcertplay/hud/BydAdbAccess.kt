package com.shilapi.xcertplay.hud

import android.content.Context
import com.carlink.byd.BydCar // CarLink
import com.carlink.byd.BydCarApi // CarLink
import com.shilapi.xcertplay.transport.VehicleGear

/**
 * What the settings page shows about access to the car's data. CarLink: through the BYD SDK only; the
 * name is DiPlay's, kept for its callers.
 */
object BydAdbAccess {
    /** UNAVAILABLE: no BYD SDK here, or it refused the app, or it gives nothing. */
    enum class State { READY, UNAVAILABLE }

    class Status(
        val state: State,
        val dashboardMode: BydClusterNaviMode? = null,
        val dashboardShowsMap: Boolean = true,
        val batteryPercent: Double? = null,
        val rangeKm: Int? = null,
        val speedKmh: Double? = null,
        val gear: VehicleGear? = null,
    )

    /** Blocking: run off the main thread. */
    fun check(context: Context): Status {
        val state = checkState(context)
        return if (state == State.READY) readStatus(context, BydCar) else Status(state)
    }

    /** Whether the car answers; reads nothing else and offers no feature conclusions. Blocking. */
    fun checkState(context: Context): State {
        BydCar.install(context)
        return state(BydCar)
    }

    internal fun state(car: BydCarApi): State {
        val answers = if (car === BydCar) BydCar.answers()
        else car.getInt(BydCar.GEARBOX_DEVICE, BydCar.GEARBOX_MODE) != null
        return if (answers) State.READY else State.UNAVAILABLE
    }

    /** Read and publish the same battery data that the settings page reports as ready. */
    internal fun readStatus(
        context: Context,
        car: BydCarApi,
        battery: () -> BydBatteryReading? = { BydBattery.read(context, car) },
    ): Status {
        val mode = BydClusterNaviMode.read(car)
        val reading = BydBatteryStatus.read(context, battery)
        val speedKmh = BydWheelSpeed.metersPerSecond(BydWheelSpeed.speedAddress(context, car).read(car))?.times(3.6)
        val gear = BydWheelSpeed.gear(BydWheelSpeed.gearAddress(context, car).read(car)?.toInt())
        return Status(
            state = State.READY,
            dashboardMode = mode,
            dashboardShowsMap = mode?.showsMap != false,
            batteryPercent = reading?.percent,
            rangeKm = reading?.rangeKm,
            speedKmh = speedKmh,
            gear = gear,
        )
    }
}
