package com.carlink.app.ui.premium

import android.content.Context
import android.hardware.usb.UsbManager
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.carlink.app.R
import com.carlink.core.core.PhoneKind
import com.carlink.core.core.Transport
import com.carlink.core.detect.PhoneClassifier
import com.carlink.core.entry.UsbRouterActivity
import com.carlink.core.settings.WirelessPath

/*
 * Cable or wireless, said the same way everywhere (Home, the Phones sheet, the switcher): a
 * cable glyph with "Cable"/"USB", or the wireless path's glyph with "Wireless · <path>".
 */

/** The glyph of how a phone reaches the screen: a USB plug, or the wireless path's glyph. */
@DrawableRes
fun transportIcon(transport: Transport?, path: WirelessPath? = null): Int = when {
    transport == Transport.USB -> R.drawable.carlink_ic_usb
    path == WirelessPath.CAR_HOTSPOT -> R.drawable.carlink_ic_wifi_tethering
    path == WirelessPath.WIFI_DIRECT -> R.drawable.carlink_ic_p2p
    else -> R.drawable.carlink_ic_wifi
}

/** "Same Wi-Fi", "Car hotspot" or "Wi-Fi Direct". */
@Composable
fun wirelessPathName(path: WirelessPath): String = stringResource(when (path) {
    WirelessPath.SAME_WIFI -> R.string.carlink_settings_method_same_wifi
    WirelessPath.CAR_HOTSPOT -> R.string.carlink_settings_method_hotspot
    WirelessPath.WIFI_DIRECT -> R.string.carlink_settings_method_direct
    WirelessPath.HEADUNIT_SERVER -> R.string.carlink_settings_method_server
})

/** "Cable", or "Wireless · Wi-Fi Direct" when the path is known. */
@Composable
fun transportLabel(transport: Transport, path: WirelessPath?): String = when {
    transport == Transport.USB -> stringResource(R.string.carlink_transport_cable)
    path != null -> stringResource(R.string.carlink_transport_with_path, stringResource(R.string.carlink_transport_wireless),
        wirelessPathName(path))
    else -> stringResource(R.string.carlink_transport_wireless)
}

/** The kinds of phone plugged in by USB right now (an iPhone, an Android phone), for "Plugged in" labels. */
fun usbPhoneKinds(context: Context): Set<PhoneKind> = runCatching {
    context.getSystemService(UsbManager::class.java)?.deviceList?.values.orEmpty()
        .map { PhoneClassifier.classifyUsb(UsbRouterActivity.describe(it)) }
        .filter { it != PhoneKind.UNKNOWN }.toSet()
}.getOrDefault(emptySet())
