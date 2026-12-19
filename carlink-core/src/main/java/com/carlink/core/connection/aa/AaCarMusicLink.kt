package com.carlink.core.connection.aa

import android.content.Context
import android.os.Build
import com.carlink.core.diagnostics.EventLog
import com.carlink.core.settings.UnifiedSettingsStore
import com.carlink.core.settings.VehicleProfile
import com.shilapi.xcertplay.hud.CarMusicLinkDrop

/**
 * Drops the phone's Bluetooth music link (A2DP) to a BYD head unit while an Android Auto session runs, and
 * connects it again after (DiPlay's [CarMusicLinkDrop]: the hidden A2DP-sink calls, calls and pairing kept, the
 * link dropped again each time the car brings it back, a refused call reported and not retried).
 *
 * Only once the car has the phone's calls link, or 10 s later: a BYD connects calls after music and only while
 * music is connected, and Android Auto leaves call sound to that link.
 *
 * BYD's own Android Auto receiver disconnects A2DP before each phone audio-focus request, and its CarPlay app
 * drops the iPhone's A2DP and HFP for the session. Only when [AaSessionSettings.dropsCarMusicLink] says so:
 * a BYD head unit whose Android Auto music plays on the head unit. Runs in the main process, like DiPlay's own
 * drop, so one owner holds the link.
 */
internal class AaCarMusicLink(private val context: Context, private val vehicleProfile: () -> VehicleProfile) {

    /** Starts the drop for a session to [phoneAddress]; [stillActive] guards a start that lands after its stop. */
    fun start(phoneAddress: String?, stillActive: () -> Boolean) {
        val settings = runCatching { UnifiedSettingsStore(context).load() }.getOrNull() ?: return
        val enabled = AaSessionSettings.dropsCarMusicLink(settings, vehicleProfile(),
            bydHeadUnit = VehicleProfile.detect(context) == VehicleProfile.BYD_DILINK,
            bydDiLink5 = Build.MODEL == "DiLink5.1")
        if (!enabled) {
            // Ends a drop an earlier session left (and restores the link), without a log line per session.
            CarMusicLinkDrop.stop(context, this) {}
            return
        }
        CarMusicLinkDrop.start(context, this, enabled = true, carBluetoothAudio = false,
            address = phoneAddress, stillActive = stillActive, callsFirst = true, log = ::log)
    }

    fun stop() = CarMusicLinkDrop.stop(context, this, ::log)

    private fun log(line: String) = EventLog.add(TAG, "Android Auto: $line")

    private companion object { const val TAG = "CarLink" }
}
