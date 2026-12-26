package com.carlink.app.ui.home

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.carlink.app.R
import com.carlink.app.ui.components.AskDialog
import com.carlink.app.ui.components.engineName
import com.carlink.app.ui.components.isolate
import com.carlink.app.ui.components.phoneIcon
import com.carlink.app.ui.flow.flowColors
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.premium.GlassSheet
import com.carlink.app.ui.premium.SheetHeader
import com.carlink.app.ui.premium.transportLabel
import com.carlink.app.ui.settings.GroupDivider
import com.carlink.app.ui.settings.LinkRow
import com.carlink.app.ui.settings.SettingsRow
import com.carlink.app.ui.theme.CarLinkTokens
import com.carlink.core.core.Engine
import com.carlink.core.core.LinkStage
import com.carlink.core.detect.PairedPhone
import com.carlink.core.core.PhoneKind
import com.carlink.core.core.Transport

/** Paired phones: tap to connect (or switch, with a confirmation while another phone projects). */
@Composable
internal fun PhonesSheet(ui: HomeUi, actions: HomeActions, onDismiss: () -> Unit) {
    var askKind by remember { mutableStateOf<PairedPhone?>(null) }
    var confirmSwitch by remember { mutableStateOf<PairedPhone?>(null) }
    var confirmForget by remember { mutableStateOf<PairedPhone?>(null) }
    var showModulePairing by remember { mutableStateOf(false) }
    val live = ui.home.link.stage == LinkStage.CONNECTED

    fun choose(phone: PairedPhone) {
        when {
            phone.kind == PhoneKind.UNKNOWN -> askKind = phone
            live && phone.name != ui.home.link.phoneName -> confirmSwitch = phone
            live -> { actions.returnToProjection(); onDismiss() }
            else -> { actions.connect(phone); onDismiss() }
        }
    }

    GlassSheet(onDismiss) {
        SheetHeader(stringResource(R.string.carlink_home_phones_title), stringResource(R.string.carlink_home_phones_hint))
        Spacer(Modifier.height(flowSizes.gap))
        // The wheel comes back to the row it left (after a confirm dialog), as in Settings' lists.
        Column(Modifier.focusRestorer().focusGroup()) {
            ui.home.phones.forEach { phone ->
                SettingsRow(isolate(phone.name), icon = phoneIcon(phone.kind), onClick = { choose(phone) }, role = Role.Button,
                    description = phone.kind.engine?.let { engineName(it) } ?: stringResource(R.string.carlink_home_kind_title),
                    value = reach(ui, phone)) {
                    // Forget and unpair this phone (asks first).
                    IconButton(onClick = { confirmForget = phone }, Modifier.size(CarLinkTokens.dimens.minTouch)) {
                        Icon(painterResource(R.drawable.carlink_ic_delete), stringResource(R.string.carlink_home_forget_title, phone.name),
                            Modifier.size(flowSizes.icon), tint = flowColors.dim)
                    }
                }
                GroupDivider()
            }
            // A module stereo cannot list the phones paired with its module: a new one connects
            // through it without being known first, and is listed once it has connected.
            if (ui.bluetoothViaModule) {
                listOf(PhoneKind.IPHONE to R.string.carlink_home_new_iphone, PhoneKind.ANDROID to R.string.carlink_home_new_android)
                    .forEach { (kind, label) ->
                        LinkRow(stringResource(label), { actions.connectNew(kind); onDismiss() }, icon = phoneIcon(kind))
                        GroupDivider()
                    }
            }
            LinkRow(stringResource(R.string.carlink_home_add_phone),
                { if (ui.bluetoothViaModule) showModulePairing = true else { actions.pairPhone(); onDismiss() } },
                icon = R.drawable.carlink_ic_add)
        }
    }

    val cancel = stringResource(R.string.carlink_home_cancel)
    // On a module stereo phones pair in the stereo's own Bluetooth settings, not Android's.
    if (showModulePairing) {
        val close = { showModulePairing = false }
        AskDialog(stringResource(R.string.carlink_home_add_phone), stringResource(R.string.carlink_home_ready_module_body),
            stringResource(R.string.carlink_home_cable_ok), close, close)
    }
    confirmForget?.let { phone ->
        AskDialog(stringResource(R.string.carlink_home_forget_title, phone.name), stringResource(R.string.carlink_home_forget_body),
            stringResource(R.string.carlink_home_forget_action), { actions.forgetPhone(phone); confirmForget = null },
            { confirmForget = null }, decline = cancel)
    }
    askKind?.let { phone ->
        val connectAs = { kind: PhoneKind ->
            actions.setPhoneKind(phone, kind); askKind = null
            actions.connect(phone.copy(kind = kind)); onDismiss()
        }
        AskDialog(stringResource(R.string.carlink_home_kind_title), isolate(phone.name),
            stringResource(R.string.carlink_home_kind_iphone), { connectAs(PhoneKind.IPHONE) }, { askKind = null },
            decline = stringResource(R.string.carlink_home_kind_android), onDecline = { connectAs(PhoneKind.ANDROID) })
    }
    confirmSwitch?.let { phone ->
        AskDialog(stringResource(R.string.carlink_home_switch_title, isolate(phone.name)),
            stringResource(R.string.carlink_home_switch_body, ui.home.link.engine?.let { engineName(it) } ?: ""),
            stringResource(R.string.carlink_home_switch_action), { confirmSwitch = null; actions.switchTo(phone); onDismiss() },
            { confirmSwitch = null }, decline = cancel)
    }
}

/** How [phone] can connect now: the running session's transport, plugged in, or wireless. */
@Composable
private fun reach(ui: HomeUi, phone: PairedPhone): String {
    val link = ui.home.link
    val transport = link.transport
    if (link.isActive && link.phoneName == phone.name && transport != null) {
        return stringResource(R.string.carlink_transport_with_path, stringResource(R.string.carlink_home_eyebrow_connected),
            transportLabel(transport, link.path ?: ui.network?.path))
    }
    // A wired session's own phone is the plugged-in one of its kind.
    val sessionKind = when (link.engine) {
        Engine.CARPLAY -> PhoneKind.IPHONE
        Engine.ANDROID_AUTO -> PhoneKind.ANDROID
        null -> null
    }
    val plugged = phone.kind in ui.home.usbKinds && !(link.isActive && transport == Transport.USB && phone.kind == sessionKind)
    return stringResource(if (plugged) R.string.carlink_transport_plugged_in else R.string.carlink_transport_wireless)
}
