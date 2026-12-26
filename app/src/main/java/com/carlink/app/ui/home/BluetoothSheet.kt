package com.carlink.app.ui.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.carlink.app.R
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.premium.GlassSheet
import com.carlink.app.ui.premium.SheetHeader
import com.carlink.app.ui.settings.GroupDivider
import com.carlink.app.ui.settings.LinkRow
import com.carlink.app.ui.settings.RadioRow

/** The Bluetooth chip on a stereo with its own Bluetooth module: which Bluetooth phones use. */
@Composable
internal fun BluetoothSheet(useAndroid: Boolean, onPick: (Boolean) -> Unit, onSettings: () -> Unit, onDismiss: () -> Unit) =
    GlassSheet(onDismiss) {
        SheetHeader(stringResource(R.string.carlink_choose_bt_title), stringResource(R.string.carlink_choose_bt_body))
        Spacer(Modifier.height(flowSizes.gap))
        Column(Modifier.selectableGroup()) {
            RadioRow(stringResource(R.string.carlink_choose_bt_module), !useAndroid, { onPick(false); onDismiss() },
                stringResource(R.string.carlink_choose_bt_module_body), R.drawable.carlink_ic_bluetooth)
            GroupDivider()
            RadioRow(stringResource(R.string.carlink_choose_bt_android), useAndroid, { onPick(true); onDismiss() },
                stringResource(R.string.carlink_choose_bt_android_body), R.drawable.carlink_ic_tablet_android)
        }
        // Android's own pairing only matters when its Bluetooth is the one in use.
        if (useAndroid) {
            GroupDivider()
            LinkRow(stringResource(R.string.carlink_home_bluetooth_settings), { onSettings(); onDismiss() },
                icon = R.drawable.carlink_ic_settings, external = true)
        }
    }
