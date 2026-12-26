package com.carlink.app.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.carlink.app.R
import com.carlink.app.ui.components.AskDialog
import com.carlink.app.ui.settings.RadioRow
import com.carlink.app.ui.components.isolate
import com.carlink.core.core.LinkProblem
import com.carlink.core.core.LinkStage
import com.carlink.core.core.LinkState
import com.carlink.core.core.Transport
import com.carlink.core.detect.PairedPhone

/**
 * Which of the four steps (0 Bluetooth or cable, 1 handshake, 2 Wi-Fi, 3 picture) a failure
 * stopped on: the step its problem belongs to, else the step the attempt was on
 * ([LinkState.step], kept by the session layer). Null when no step fits (a permission, the
 * engine on this screen), the attempt had no transport, or a check before the start blocked a
 * later step (Wi-Fi off, CarPlay files missing): the timeline would show steps as done that
 * never ran.
 */
internal fun failedStep(link: LinkState): Int? {
    if (link.stage != LinkStage.FAILED || link.transport == null) return null
    val byProblem = when (link.problem) {
        LinkProblem.BLUETOOTH_OFF, LinkProblem.PHONE_NOT_PAIRED, LinkProblem.PAIRING_LOST, LinkProblem.NO_IPHONE_SELECTED,
        LinkProblem.BLUETOOTH, LinkProblem.BLUETOOTH_UNUSABLE, LinkProblem.PHONE_DID_NOT_ANSWER, LinkProblem.EXTERNAL_BLUETOOTH, LinkProblem.EXTERNAL_MODULE,
        LinkProblem.USB -> 0
        LinkProblem.PHONE_REFUSED_WIFI, LinkProblem.PHONE_NEVER_REACHED_CAR, LinkProblem.PHONE_DID_NOT_JOIN,
        LinkProblem.CAR_WIFI_SETUP_FAILED -> 2
        LinkProblem.LINK_TOO_WEAK, LinkProblem.PICTURE_DECODER -> 3
        LinkProblem.CARPLAY_AUTH_MISSING, LinkProblem.CARPLAY_AUTH_FAILED, LinkProblem.WIFI_OFF, LinkProblem.LOCATION_OFF, LinkProblem.SAME_WIFI_DETAILS_MISSING,
        LinkProblem.SAME_WIFI_NOT_JOINED, LinkProblem.CAR_HOTSPOT_DETAILS_MISSING, LinkProblem.CAR_HOTSPOT_OFF,
        LinkProblem.PERMISSIONS, LinkProblem.OVERLAY, LinkProblem.VPN_CONSENT, LinkProblem.HEAD_UNIT_SERVER_OFF,
        LinkProblem.HEAD_UNIT_SERVER_STUCK, LinkProblem.MIC_PRIVACY, LinkProblem.CAMERA_PRIVACY -> return null
        LinkProblem.ENGINE, null -> null
    }
    return byProblem ?: link.step.takeIf { it in 1..4 }?.minus(1)
}

/** A wireless failure on the Bluetooth or handshake step: forgetting the phone and pairing again may clear it. */
internal fun offersRepair(link: LinkState): Boolean =
    link.transport == Transport.WIRELESS && (failedStep(link) ?: -1) in 0..1 &&
        link.problem != LinkProblem.BLUETOOTH_OFF && link.problem != LinkProblem.EXTERNAL_BLUETOOTH && link.problem != LinkProblem.BLUETOOTH_UNUSABLE &&
        link.problem != LinkProblem.EXTERNAL_MODULE

/**
 * "Forget and re-pair": asks first, names what goes, and lets the driver pick the phone when
 * there is more than one. [initial] is preselected (the phone that just failed).
 */
@Composable
internal fun ForgetRepairDialog(phones: List<PairedPhone>, initial: PairedPhone?, onConfirm: (PairedPhone) -> Unit, onDismiss: () -> Unit) {
    var chosen by rememberSaveable { mutableStateOf((initial ?: phones.firstOrNull())?.address) }
    val phone = phones.firstOrNull { it.address == chosen } ?: initial
    AskDialog(
        // With a list to pick from, the list names the phone: a title that changed with it could wrap differently.
        title = phone?.takeIf { phones.size <= 1 }?.let { stringResource(R.string.carlink_repair_title, isolate(it.name)) }
            ?: stringResource(R.string.carlink_repair_action),
        body = stringResource(R.string.carlink_repair_body),
        confirm = stringResource(R.string.carlink_repair_confirm), onConfirm = { phone?.let(onConfirm) },
        onDismiss = onDismiss, decline = stringResource(R.string.carlink_home_cancel),
        content = if (phones.size > 1) {{
            Column(Modifier.selectableGroup()) {
                phones.forEach { p -> RadioRow(isolate(p.name), p.address == chosen, { chosen = p.address }) }
            }
        }} else null,
    )
}

/** The phone a failure was about: the paired phone of that name, else Home's default one. */
internal fun failedPhone(ui: HomeUi): PairedPhone? =
    ui.home.phones.firstOrNull { it.name == ui.home.link.phoneName } ?: ui.home.defaultPhone

