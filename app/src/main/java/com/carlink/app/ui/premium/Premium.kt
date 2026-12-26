package com.carlink.app.ui.premium

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.carlink.app.ui.flow.ButtonStyle
import com.carlink.app.ui.flow.FlowButton
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.flow.flowText
import com.carlink.app.ui.theme.CarLinkTokens
import com.carlink.app.ui.theme.UiProfile
import com.carlink.app.ui.theme.LocalLiteRendering

/** Glass: a faint white fill with a top-lit 1dp edge (white 16% → 4%). */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(CarLinkTokens.dimens.gutter),
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = CarLinkTokens.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .clip(shape)
            .background(if (pressed) colors.glassFillPressed else colors.glassFill)
            .border(glassBorder(), shape)
            .then(if (onClick != null) Modifier.clickable(interaction, indication = androidx.compose.material3.ripple(),
                role = Role.Button, onClick = onClick) else Modifier)
            .padding(contentPadding),
    ) {
        // Glass is not a Material Surface: give its text the theme's color instead of the black default.
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { content() }
    }
}

/**
 * Glass's top-lit 1dp edge (white 16% → 4%); in lite rendering a solid hairline of the middle tone.
 */
@Composable
fun glassBorder(width: Dp = 1.dp): BorderStroke {
    val colors = CarLinkTokens.colors
    return if (LocalLiteRendering.current) BorderStroke(width, lerp(colors.glassStrokeTop, colors.glassStrokeBottom, 0.5f))
    else BorderStroke(width, Brush.verticalGradient(listOf(colors.glassStrokeTop, colors.glassStrokeBottom)))
}

/** The quiet label of a group, in sentence case ("Start", "Wireless"). */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = CarLinkTokens.colors.onSurfaceTertiary) {
    Text(text, modifier, style = flowText(flowSizes.label), color = color, maxLines = 1)
}

/** A state in a line: a small dot and the word, in the state's colour. */
@Composable
fun TellTale(text: String, color: Color, modifier: Modifier = Modifier) {
    val car = CarLinkTokens.profile == UiProfile.CAR
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(if (car) 10.dp else 8.dp).background(color, CircleShape))
        Spacer(Modifier.width(if (car) 12.dp else 8.dp))
        Text(text, style = flowText(flowSizes.label), color = color, maxLines = 1)
    }
}

/**
 * A small rounded tile that seats an icon, tinted by [tint] when it carries a state (Bluetooth on,
 * same Wi-Fi) and neutral otherwise. Used in status cells, setting rows and lists.
 */
@Composable
fun IconTile(@DrawableRes icon: Int, modifier: Modifier = Modifier, tint: Color? = null, size: Dp = CarLinkTokens.dimens.avatarRow) {
    val ink = MaterialTheme.colorScheme.onSurface
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.3f))
            .background(tint?.copy(alpha = 0.14f) ?: ink.copy(alpha = 0.06f))
            .border(1.dp, (tint ?: ink).copy(alpha = if (tint != null) 0.22f else 0.08f), RoundedCornerShape(size * 0.3f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), null, Modifier.size(size * 0.5f), tint = tint ?: ink)
    }
}

/** The one primary action of a state. */
@Composable
fun IonButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    FlowButton(text, ButtonStyle.SOLID, onClick, modifier, compact = true)

/** A round glass icon button (Back, Settings, Close) at the minimum touch size. */
@Composable
fun RoundGlassIconButton(@DrawableRes icon: Int, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val dimens = CarLinkTokens.dimens
    GlassCard(modifier.size(dimens.minTouch), shape = CircleShape, onClick = onClick, contentPadding = PaddingValues(0.dp)) {
        Icon(painterResource(icon), contentDescription, Modifier.align(Alignment.Center).size(dimens.iconSecondary * 0.9f),
            tint = MaterialTheme.colorScheme.onSurface)
    }
}

/** Secondary actions (Cancel, Disconnect, Use a cable). */
@Composable
fun GlassButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    FlowButton(text, ButtonStyle.GHOST, onClick, modifier, compact = true)
