package com.carlink.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.carlink.app.R
import com.carlink.app.ui.theme.CarLinkTokens
import com.carlink.core.core.Engine
import com.carlink.core.core.PhoneKind
import com.carlink.core.core.Transport

/** Small shared building blocks. Every size comes from CarLinkTokens.dimens. */

/**
 * The CarLink brand mark, cropped tight to the glyph. Two tinted layers so it follows the active
 * day/night palette: the body in [MaterialTheme.colorScheme.onSurface], the node in the Ion accent.
 * The geometry comes from design/logo/tools/build_logo.py (swap the two drawables to change logo).
 */
@Composable
fun CarLinkMark(
    modifier: Modifier = Modifier,
    primaryTint: Color = MaterialTheme.colorScheme.onSurface,
    accentTint: Color = MaterialTheme.colorScheme.primary,
) {
    Box(modifier) {
        Icon(painterResource(R.drawable.carlink_logo_mark_primary), null, Modifier.matchParentSize(), tint = primaryTint)
        Icon(painterResource(R.drawable.carlink_logo_mark_accent), null, Modifier.matchParentSize(), tint = accentTint)
    }
}

/**
 * One glyph per phone type that still reads at 24dp: Material's iPhone and Android handsets differ
 * only by a dot, so Android phones get the Android glyph and unknown devices a question mark.
 */
@DrawableRes
fun phoneIcon(kind: PhoneKind): Int = when (kind) {
    PhoneKind.IPHONE -> R.drawable.carlink_ic_phone_iphone
    PhoneKind.ANDROID -> R.drawable.carlink_ic_android
    PhoneKind.UNKNOWN -> R.drawable.carlink_ic_device_unknown
}

@Composable
fun engineName(engine: Engine): String = stringResource(
    if (engine == Engine.CARPLAY) R.string.carlink_engine_carplay else R.string.carlink_engine_android_auto)

@Composable
fun transportName(transport: Transport): String = stringResource(
    if (transport == Transport.USB) R.string.carlink_transport_usb else R.string.carlink_transport_wireless)

