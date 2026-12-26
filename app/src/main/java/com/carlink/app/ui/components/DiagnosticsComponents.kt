package com.carlink.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.carlink.app.R
import com.carlink.app.ui.theme.CarLinkTokens
import com.carlink.app.ui.theme.UiProfile
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Components for Diagnostics and About: a tile grid, QR codes, a side sheet for parked reading
 * and credit entries. Sizes come from CarLinkTokens.dimens.
 */

/**
 * Lays tiles out in rows of equal width, as many per row as fit at [minTileWidth] (at most
 * [maxColumns]). A short last row keeps the same tile width.
 */
@Composable
fun StatGrid(count: Int, modifier: Modifier = Modifier, minTileWidth: Dp = if (CarLinkTokens.profile == UiProfile.CAR) 240.dp else 150.dp,
             maxColumns: Int = 4, tile: @Composable (index: Int, modifier: Modifier) -> Unit) {
    val gap = CarLinkTokens.dimens.targetGap
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = ((maxWidth + gap) / (minTileWidth + gap)).toInt().coerceIn(1, maxColumns)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (start in 0 until count step columns) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (i in start until start + columns) {
                        if (i < count) tile(i, Modifier.weight(1f).fillMaxHeight()) else Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * Encodes [content] as a QR code, one pixel per module (scaled up without filtering when
 * drawn). Error correction M; the quiet zone is drawn by [QrCode]'s padding.
 */
fun qrBitmap(content: String, dark: Int, light: Int): ImageBitmap? = runCatching {
    // M first; L holds ~25 % more, so a link too long for M still shows a code instead of a blank square.
    val matrix = listOf(ErrorCorrectionLevel.M, ErrorCorrectionLevel.L).firstNotNullOf { level ->
        runCatching {
            QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0,
                mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to level, EncodeHintType.CHARACTER_SET to "UTF-8"))
        }.getOrNull()
    }
    val pixels = IntArray(matrix.width * matrix.height) { i ->
        if (matrix[i % matrix.width, i / matrix.width]) dark else light
    }
    Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}.getOrNull()

/**
 * A scannable QR code. Scanners expect dark modules on a light field, so the code is always
 * drawn that way: on the light theme's lowest surface, or on the dark theme's text color
 * (#E8EDF3, not pure white) at night. Never mirrored in RTL.
 */
@Composable
fun QrCode(content: String, size: Dp, contentDescription: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val darkTheme = scheme.background.luminance() < 0.5f
    val field = if (darkTheme) scheme.onSurface else scheme.surfaceContainerLowest
    val modules = if (darkTheme) scheme.background else scheme.onSurface
    val bitmap = remember(content, field, modules) { qrBitmap(content, modules.toArgb(), field.toArgb()) }
    Box(
        modifier.size(size).clip(MaterialTheme.shapes.small).background(field)
            .padding(size / 10)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.None)
            }
        }
    }
}

/** A QR code with a caption and the address in small left-to-right text below it. */
@Composable
fun QrPanel(title: String, url: String, size: Dp, modifier: Modifier = Modifier) {
    val display = url.removePrefix("https://")
    Column(modifier.width(size), horizontalAlignment = Alignment.CenterHorizontally) {
        QrCode(url, size, stringResource(R.string.carlink_about_qr_a11y, display))
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(ltr(display), style = MaterialTheme.typography.bodySmall, color = CarLinkTokens.colors.onSurfaceTertiary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
