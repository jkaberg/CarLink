package com.shilapi.xcertplay.hud

import android.content.Context
import android.os.Build
import com.carlink.byd.BydCar // CarLink
import com.carlink.byd.BydCarApi // CarLink

data class BydVehicleProbeOutcome(
    val access: BydAdbAccess.State,
    val capabilities: BydVehicleCapabilities? = null,
    val error: String? = null,
)

/** User-initiated, read-only detection for controller-13 / DiLink 3 head units. */
object BydVehicleCapabilityProbe {
    // One probe at a time: a cancelled automatic re-probe still reading must not overlap a new one.
    @Synchronized
    fun probe(context: Context, persist: Boolean = true, car: BydCarApi = BydCar): BydVehicleProbeOutcome {
        val app = context.applicationContext
        BydCar.install(app) // CarLink
        val access = BydAdbAccess.state(car)
        if (access != BydAdbAccess.State.READY) return BydVehicleProbeOutcome(access)
        return finishProbe(app, access, probeFields(car, Build.VERSION.SDK_INT), persist)
    }

    internal fun finishProbe(
        context: Context,
        access: BydAdbAccess.State,
        batch: ProbeBatch,
        persist: Boolean,
    ): BydVehicleProbeOutcome {
        if (!batch.complete) {
            return BydVehicleProbeOutcome(access, error = "no BYD field answered")
        }
        val capabilities = batch.capabilities
        if (persist) BydVehicleFieldStore.save(context, capabilities)
        return BydVehicleProbeOutcome(access, capabilities)
    }

    internal data class ProbeBatch(
        val capabilities: BydVehicleCapabilities,
        val repliedFields: Int,
    ) {
        /** CarLink: every field answered (a value or a definite unsupported reply); one without an answer is not saved. */
        val complete: Boolean get() = repliedFields == BydVehicleField.entries.size
    }

    internal fun probeFields(
        car: BydCarApi,
        sdkInt: Int,
        firmwareKey: String = BydVehicleFieldStore.firmwareKey(),
    ): ProbeBatch {
        var repliedFields = 0
        val results = LinkedHashMap<BydVehicleField, BydFieldProbeResult>()
        for (field in BydVehicleField.entries) {
            var accepted: BydFieldProbeResult? = null
            var replied = false
            for (candidate in candidates(field, car, sdkInt)) {
                val value = candidate.read(car) ?: continue
                replied = true
                if (plausible(field, value)) {
                    accepted = BydFieldProbeResult(field, true, candidate, value)
                    break
                }
            }
            if (replied) repliedFields++
            results[field] = accepted ?: BydFieldProbeResult(
                field, false, null, failure = if (replied) "unsupported reply" else "no answer",
            )
        }
        return ProbeBatch(
            capabilities = BydVehicleCapabilities(
                fields = results,
                catalogAvailable = BydVehicleField.entries.any { it.sdkFid(car) != null },
                firmwareKey = firmwareKey,
            ),
            repliedFields = repliedFields,
        )
    }

    private fun candidates(field: BydVehicleField, car: BydCarApi, sdkInt: Int): List<BydReadAddress> {
        val values = ArrayList<BydReadAddress>()
        field.sdkFid(car)?.let { fid ->
            values += BydReadAddress(field.sdkDevice(car), fid, field.transaction, BydFieldSource.FIRMWARE) // CarLink: the firmware's device id
        }
        if (sdkInt <= Build.VERSION_CODES.Q) values += known13(field)
        values += BydReadAddress(field.defaultDevice, field.defaultFid, field.transaction, BydFieldSource.DEFAULT)
        return values.distinctBy { Triple(it.transaction, it.device, it.fid) }
    }

    /** Field reports observed on controller-13 / DiLink 3; every value is still live-probed. */
    private fun known13(field: BydVehicleField): List<BydReadAddress> = when (field) {
        BydVehicleField.SPEED -> listOf(BydReadAddress(1013, -1176502256, 7, BydFieldSource.KNOWN_13))
        BydVehicleField.GEAR -> listOf(BydReadAddress(1011, 555745336, 5, BydFieldSource.KNOWN_13))
        BydVehicleField.SOC -> listOf(BydReadAddress(1014, 1033543720, 7, BydFieldSource.KNOWN_13))
        BydVehicleField.BMS_STATE -> listOf(
            BydReadAddress(1009, 1231032336, 5, BydFieldSource.KNOWN_13),
            BydReadAddress(1009, 876611608, 5, BydFieldSource.KNOWN_13),
        )
        else -> emptyList()
    }

    private fun plausible(field: BydVehicleField, value: Double): Boolean = value.isFinite() && when (field) {
        BydVehicleField.SPEED, BydVehicleField.REMAINING_KWH -> value in 0.0..300.0
        BydVehicleField.GEAR -> value in 1.0..6.0
        BydVehicleField.SOC -> value in 0.0..100.0
        BydVehicleField.RANGE -> value in 0.0..3000.0
        BydVehicleField.BMS_STATE -> value in 0.0..255.0
    }

    internal fun publishBatteryReading(context: Context, capabilities: BydVehicleCapabilities) {
        if (!BydOutputSettings.legacyVehicleProbe(context)) return
        if (!capabilities.batterySupported) return
        val percent = capabilities.result(BydVehicleField.SOC).value ?: return
        val range = capabilities.result(BydVehicleField.RANGE).value?.toInt() ?: return
        val measured = capabilities.result(BydVehicleField.REMAINING_KWH).value
        val charging = capabilities.result(BydVehicleField.BMS_STATE).value?.toInt() == 1
        BydBatteryStatus.publishProbeReading(context, BydBatteryReading(percent, range, measured, charging))
    }
}
