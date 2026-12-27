package com.shilapi.xcertplay

import android.content.Context
import com.shilapi.xcertplay.hud.BydAdbAccess
import com.shilapi.xcertplay.hud.BydVehicleCapabilityProbe
import com.shilapi.xcertplay.hud.BydVehicleProbeOutcome

/** Test seam for the blocking car work launched by the host settings page. */
internal interface BydVehicleSettingsBackend {
    fun check(context: Context): BydAdbAccess.Status // CarLink: the SDK, nothing to ask for
    fun checkState(context: Context): BydAdbAccess.State
    fun probe(context: Context, persist: Boolean): BydVehicleProbeOutcome
    fun execute(name: String, block: () -> Unit)
}

internal object AndroidBydVehicleSettingsBackend : BydVehicleSettingsBackend {
    override fun check(context: Context) = BydAdbAccess.check(context)

    override fun checkState(context: Context) = BydAdbAccess.checkState(context)

    override fun probe(context: Context, persist: Boolean) =
        BydVehicleCapabilityProbe.probe(context, persist)

    override fun execute(name: String, block: () -> Unit) {
        Thread(block, name).start()
    }
}

/** Replaced only by Robolectric tests; production always uses [AndroidBydVehicleSettingsBackend]. */
internal object BydVehicleSettingsBackendProvider {
    @Volatile var current: BydVehicleSettingsBackend = AndroidBydVehicleSettingsBackend

    fun reset() {
        current = AndroidBydVehicleSettingsBackend
    }
}
