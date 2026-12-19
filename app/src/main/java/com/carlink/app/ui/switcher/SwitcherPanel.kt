package com.carlink.app.ui.switcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.carlink.app.R
import com.carlink.app.switcher.SafeInsets
import com.carlink.app.switcher.Spot
import com.carlink.app.switcher.panelSpot
import com.carlink.app.ui.components.engineName
import com.carlink.app.ui.components.isolate
import com.carlink.app.ui.flow.ButtonStyle
import com.carlink.app.ui.flow.FlowButton
import com.carlink.app.ui.flow.FlowMaterial
import com.carlink.app.ui.flow.flowColors
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.flow.flowText
import com.carlink.app.ui.flow.flowTitle
import com.carlink.app.ui.home.PairButton
import com.carlink.app.ui.home.PhoneRow
import com.carlink.app.ui.home.SettingsCog
import com.carlink.app.ui.home.phoneRuns
import com.carlink.app.ui.theme.LocalLiteRendering
import com.carlink.core.core.Engine
import com.carlink.core.core.LinkStage
import com.carlink.core.core.LinkState
import com.carlink.core.core.PhoneKind
import com.carlink.core.core.Transport
import com.carlink.core.detect.PairedPhone
import kotlinx.coroutines.delay

/*
 * The floating button and its list. One job: switch phone. The button opens the phones; a tap on one
 * connects it. Beside the title, one button pairs a new phone and the cog opens Settings. SwitcherController puts both in overlay windows.
 */

/** Everything the list shows; built by SwitcherController, faked by the gallery. */
@Immutable
data class SwitcherUi(
    /** The session as Home sees it ([com.carlink.core.connection.toLinkState]). */
    val link: LinkState,
    /** Paired phones of a known kind other than the one projecting. */
    val otherPhones: List<PairedPhone> = emptyList(),
    /** Opened from the steering wheel: the first phone takes the focus. */
    val wheel: Boolean = false,
)

/** What the list can do; SwitcherController implements it. */
interface SwitcherActions {
    fun switchTo(phone: PairedPhone) {}
    /** The session's own phone, after its picture stopped. */
    fun retry() {}
    /** No other phone is known: Home adds one. */
    fun addPhone() {}
    /** The car's own Bluetooth screen. */
    fun pairPhone() {}
    fun openSettings() {}
}

/** The button's dot: none (connected), a question waiting (switch prompt), reconnecting, or stopped. */
enum class SwitcherStatus { OK, LIVE, WARN, ERR }

/** The button's state for [link]. Pure, so every state is unit-tested. */
fun switcherStatus(link: LinkState, prompting: Boolean = false): SwitcherStatus = when {
    prompting -> SwitcherStatus.LIVE
    link.stage == LinkStage.CONNECTED -> SwitcherStatus.OK
    link.stage == LinkStage.FAILED -> SwitcherStatus.ERR
    else -> SwitcherStatus.WARN
}

@Composable
internal fun switcherPanelWidth(): Dp = flowSizes.panelWidth * 1.04f

/** The card: the other phones first, then the running one, greyed out. Nothing asks again: the tap on a phone is the choice. */
@Composable
fun SwitcherPanel(ui: SwitcherUi, actions: SwitcherActions, modifier: Modifier = Modifier) {
    FlowMaterial {
        val c = flowColors
        val s = flowSizes
        val focus = remember { FocusRequester() }
        // One frame for the list to be placed; a touch-opened one shows no ring.
        LaunchedEffect(ui.wheel) { if (ui.wheel) { delay(16); runCatching { focus.requestFocus() } } }
        SwitcherCard(modifier.width(switcherPanelWidth())) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = s.gap * 0.5f), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.carlink_home_switch_phone_heading), style = flowText(s.heading), color = c.fg,
                    modifier = Modifier.weight(1f).semantics { heading() })
                PairButton(actions::pairPhone)
                SettingsCog(actions::openSettings)
            }
            Column(verticalArrangement = Arrangement.spacedBy(s.gap * 0.5f)) {
                val first = Modifier.focusRequester(focus)
                ui.otherPhones.forEachIndexed { i, phone ->
                    PhoneRow(isolate(phone.name), phoneRuns(phone), phone.kind, { actions.switchTo(phone) }, if (i == 0) first else Modifier)
                }
                if (ui.otherPhones.isEmpty()) PhoneRow(stringResource(R.string.carlink_home_add_phone), null, null, actions::addPhone, first)
                CurrentPhone(ui.link, actions)
            }
        }
    }
}

/** The session's own phone: greyed out while it runs or reconnects; a tap tries again once its picture stopped. */
@Composable
private fun CurrentPhone(link: LinkState, actions: SwitcherActions) {
    val stopped = link.stage == LinkStage.FAILED
    PhoneRow(link.phoneName?.let(::isolate) ?: link.engine?.let { engineName(it) }.orEmpty(),
        stringResource(when {
            link.stage == LinkStage.CONNECTED -> R.string.carlink_home_eyebrow_connected
            stopped -> R.string.carlink_switcher_stopped_retry
            else -> R.string.carlink_home_eyebrow_connecting
        }),
        if (link.engine == Engine.CARPLAY) PhoneKind.IPHONE else PhoneKind.ANDROID,
        if (stopped) actions::retry else null, subColor = if (stopped) flowColors.err else flowColors.dim)
}

/**
 * The open list in its full-screen window: the card beside the button at [anchor] (placed by
 * [panelSpot], the same rule the gallery uses) over the dimmed picture, and everywhere else a catcher
 * whose tap only closes the list, so it never also presses the phone's picture.
 */
@Composable
fun SwitcherOverlay(ui: SwitcherUi, actions: SwitcherActions, anchor: Spot, buttonPx: Int, insets: SafeInsets, onOutside: () -> Unit) {
    val noRipple = remember { MutableInteractionSource() }
    Layout(
        content = {
            // Taps on the card's own surface stay on the card.
            SwitcherPanel(ui, actions, Modifier.pointerInput(Unit) { detectTapGestures {} })
        },
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable(noRipple, indication = null, onClick = onOutside),
    ) { measurables, constraints ->
        val gap = 16.dp.roundToPx()
        val card = measurables.first().measure(Constraints(maxWidth = (constraints.maxWidth - 2 * gap).coerceAtLeast(0),
            maxHeight = (constraints.maxHeight - insets.top - insets.bottom - 2 * gap).coerceAtLeast(0)))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val spot = panelSpot(anchor, buttonPx, card.width, card.height, constraints.maxWidth, constraints.maxHeight, insets, gap)
            card.place(spot.x, spot.y)
        }
    }
}

/** The card's surface. [content] that does not fit (a short phone in landscape) scrolls rather than being cut. */
@Composable
internal fun SwitcherCard(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = flowColors
    val s = flowSizes
    val shape = RoundedCornerShape(s.panelRadius)
    Column(
        modifier
            .then(if (LocalLiteRendering.current) Modifier else Modifier.shadow(18.dp, shape, clip = false, ambientColor = Color.Black,
                spotColor = Color.Black))
            .background(c.panel, shape).border(1.dp, c.line, shape)
            .focusGroup()
            .verticalScroll(rememberScrollState())
            .padding(start = s.gap * 1.1f, end = s.gap * 1.1f, top = s.gap * 1.1f, bottom = s.gap * 0.9f),
        content = content,
    )
}

/** A question or a short statement at the top of the card: an optional coloured kicker, the light title, the dim line. */
@Composable
private fun Ask(kick: String?, title: String, body: String, error: Boolean = false) {
    val c = flowColors
    val s = flowSizes
    Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = s.gap * 0.8f)
        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        if (kick != null) Text(kick, style = flowText(s.label, FontWeight.Medium), color = if (error) c.err else c.accText)
        Text(title, style = flowTitle(s.heading * 1.45f), color = c.fg, modifier = Modifier.padding(top = 6.dp).semantics { heading() })
        Text(body, style = flowText(s.value, line = 1.4f), color = c.dim, modifier = Modifier.padding(top = 10.dp))
    }
}

// --- The switch prompt -------------------------------------------------------------------------

/**
 * A second phone was plugged in: "Switch to <phone>?" with Switch (focused) and Not now, and a
 * line that drains until [deadline] (uptime), when the controller answers Not now. Outside taps
 * do not answer it.
 */
@Composable
fun SwitchPromptCard(phoneName: String, newEngine: Engine, currentEngine: Engine, newTransport: Transport, deadline: Long,
                     totalMillis: Long, onSwitch: () -> Unit, onDecline: () -> Unit, modifier: Modifier = Modifier) {
    FlowMaterial {
        val c = flowColors
        val s = flowSizes
        SwitcherCard(modifier.width(switcherPanelWidth())) {
            Ask(stringResource(R.string.carlink_switcher_plugged_in), stringResource(R.string.carlink_home_switch_title, isolate(phoneName)),
                stringResource(R.string.carlink_switcher_prompt_body, engineName(newEngine),
                    stringResource(if (newTransport == Transport.USB) R.string.carlink_transport_usb_cable else R.string.carlink_transport_wireless),
                    engineName(currentEngine)))
            val focus = remember { FocusRequester() }
            Row(Modifier.fillMaxWidth().focusGroup(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                FlowButton(stringResource(R.string.carlink_home_switch_action), ButtonStyle.SOLID, onSwitch,
                    Modifier.weight(1f).focusRequester(focus), compact = true, sidePadding = 12.dp)
                FlowButton(stringResource(R.string.carlink_switcher_not_now), ButtonStyle.GHOST, onDecline, Modifier.weight(1f), compact = true,
                    sidePadding = 12.dp)
            }
            LaunchedEffect(Unit) { delay(16); runCatching { focus.requestFocus() } }
            // A clock, not an animation: it also runs with "Remove animations", and redraws twice a second at most.
            var now by remember { mutableLongStateOf(android.os.SystemClock.uptimeMillis()) }
            LaunchedEffect(deadline) {
                while (now < deadline) { delay(500); now = android.os.SystemClock.uptimeMillis() }
            }
            val left = ((deadline - now).toFloat() / totalMillis).coerceIn(0f, 1f)
            BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = s.gap * 0.8f).height(2.dp)
                .background(c.line, RoundedCornerShape(1.dp))) {
                Box(Modifier.fillMaxHeight().width(maxWidth * left).background(c.accText, RoundedCornerShape(1.dp)))
            }
        }
    }
}

// --- The button --------------------------------------------------------------------------------

/**
 * The floating button: a 72 dp disc (in its 76 dp touch window) with a phone between two turning
 * arrows. [active] while its list is open (an accent ring). Fading is done by its window.
 */
@Composable
fun SwitcherButton(status: SwitcherStatus, active: Boolean, modifier: Modifier = Modifier) {
    FlowMaterial {
        val c = flowColors
        val disc = if (c.dark) Color(0xDB0D0D0E) else Color(0xEBFFFFFF)
        val lite = LocalLiteRendering.current
        // Sized by its window (76 dp in CarLink's own scale), the disc a share of it, so the two always agree.
        BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val size = maxWidth * (com.carlink.app.switcher.ButtonGeometry.DISC_DP.toFloat() / com.carlink.app.switcher.ButtonGeometry.TOUCH_DP)
            Box(
                Modifier.size(size)
                    .then(if (lite) Modifier else Modifier.shadow(3.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black))
                    .background(disc, CircleShape)
                    .border(if (active) 2.dp else 1.dp, if (active) c.accText else c.fg.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.carlink_ic_switch_phone), null, Modifier.size(size * 0.6f), tint = c.fg)
            }
            // Only when something needs the driver: a dot with a ring of the disc's colour, so it reads on any picture.
            if (status == SwitcherStatus.OK) return@BoxWithConstraints
            val unit = size / com.carlink.app.switcher.ButtonGeometry.DISC_DP
            Box(Modifier.align(Alignment.TopEnd).padding(top = unit * 6, end = unit * 6).size(unit * 20).background(disc, CircleShape),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(unit * 14).background(statusColor(status), CircleShape))
            }
        }
    }
}

@Composable
private fun statusColor(status: SwitcherStatus): Color = with(flowColors) {
    when (status) {
        SwitcherStatus.OK -> ok
        SwitcherStatus.LIVE -> accText
        SwitcherStatus.WARN -> warn
        SwitcherStatus.ERR -> err
    }
}

/** The phones the panel offers: paired, of a known kind, and not the one projecting. */
fun switchCandidates(phones: List<PairedPhone>, currentAddress: String?, currentName: String?): List<PairedPhone> =
    phones.filter { phone ->
        phone.kind != PhoneKind.UNKNOWN &&
            !(currentAddress != null && phone.address.equals(currentAddress, ignoreCase = true)) &&
            // USB sessions have no address; the name is all CarLink knows.
            !(currentAddress == null && currentName != null && phone.name == currentName)
    }
