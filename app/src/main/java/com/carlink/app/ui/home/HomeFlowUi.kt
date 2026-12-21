package com.carlink.app.ui.home

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.carlink.app.R
import com.carlink.app.ui.Route
import com.carlink.app.ui.components.engineName
import com.carlink.app.ui.components.isolate
import com.carlink.app.ui.flow.ButtonStyle
import com.carlink.app.ui.flow.FlowButton
import com.carlink.app.ui.flow.FlowColors
import com.carlink.app.ui.flow.FlowSizes
import com.carlink.app.ui.flow.flowColors
import com.carlink.app.ui.flow.flowFocus
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.flow.flowText
import com.carlink.app.ui.flow.flowTitle
import com.carlink.app.ui.offersAndroidAutoOnScreen
import com.carlink.app.ui.theme.CarLinkTokens
import com.carlink.app.ui.theme.LocalReduceMotion
import com.carlink.app.ui.theme.UiProfile
import com.carlink.core.core.Engine
import com.carlink.core.core.LinkNoticeKind
import com.carlink.core.core.LinkProblem
import com.carlink.core.core.LinkState
import com.carlink.core.core.PhoneKind
import com.carlink.core.core.Transport
import com.carlink.core.detect.PairedPhone
import com.carlink.core.settings.ConnectionMethod

/** What Home opens itself: its dialogs (state hoisted to [HomeContent]). */
internal class HomeLocal(
    val cableHelp: () -> Unit = {},
    val wifiPassword: () -> Unit = {},
    val repair: () -> Unit = {},
)

/**
 * Home: one thing at a time. "Which phone?" with a card per phone, the same cards while one connects, or
 * one sentence and its fix when something is in the way. Everything else is behind the cog.
 */
@Composable
internal fun FlowHome(ui: HomeUi, actions: HomeActions, local: HomeLocal) {
    val s = flowSizes
    val mode = homeMode(ui.home, ui.permissionsNeeded, ui.cableOnly, ui.bluetoothViaModule)
    val primary = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current.inputMode
    // Wheel and D-pad start on the state's next step; touch never shows a ring.
    LaunchedEffect(mode, inputMode) { if (inputMode == InputMode.Keyboard) runCatching { primary.requestFocus() } }

    Box(Modifier.fillMaxSize().background(flowColors.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        when {
            mode.choosesPhone(ui) -> ChoosePhone(mode, ui, actions, primary)
            else -> Message(mode, ui, actions, local, primary)
        }
        Row(Modifier.align(Alignment.TopEnd).padding(s.gap)) {
            PairButton(actions::openBluetoothSettings)
            SettingsCog({ actions.navigate(Route.SETTINGS) })
        }
    }
}

/** Whether Home shows the phones' cards: a phone to choose is known (or connects through the stereo's module), or one is connecting. */
internal fun HomeMode.choosesPhone(ui: HomeUi): Boolean = when (this) {
    HomeMode.CONNECTED, HomeMode.READY_PHONE, HomeMode.CONNECTING, HomeMode.NOT_ANSWERING -> true
    HomeMode.READY_EMPTY -> ui.home.phones.isNotEmpty() || ui.bluetoothViaModule
    else -> false
}

/** The cog that opens Settings (Home's corner, and the floating button's list). */
@Composable
internal fun SettingsCog(onClick: () -> Unit) = CornerButton(R.drawable.carlink_ic_settings, stringResource(R.string.carlink_home_settings), onClick)

/** Beside the cog: opens the car's own Bluetooth screen to pair a phone. */
@Composable
internal fun PairButton(onClick: () -> Unit) =
    CornerButton(R.drawable.carlink_ic_bluetooth_searching, stringResource(R.string.carlink_settings_bluetooth), onClick)

@Composable
private fun CornerButton(icon: Int, label: String, onClick: () -> Unit) {
    val s = flowSizes
    Box(Modifier.size(s.button * 0.8f).flowFocus(CircleShape).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), label, Modifier.size(s.icon * 1.3f),
            tint = flowColors.dim)
    }
}

// --- Which phone? ------------------------------------------------------------------------------

/** What a card's phone is doing; its words are the card's second line. */
internal enum class CardState { IDLE, CONNECTING, NOT_ANSWERING, MISSED, CONNECTED }

/** One card: a phone, or another way to start ([art] null). */
private class Choice(val name: String, val sub: String?, val state: CardState = CardState.IDLE, val art: PhoneKind? = null,
                     /** How far its connection is, 1-4. */
                     val step: Int = 0, val onHold: (() -> Unit)? = null, val onClick: () -> Unit) {
    /** The session's own phone. */
    val current get() = connecting || state == CardState.CONNECTED
    /** A tap on it cancels. */
    val connecting get() = state == CardState.CONNECTING || state == CardState.NOT_ANSWERING
}

/** [phone] is the session's: by its address, or by its name on a cable (no Bluetooth address). */
internal fun sessionPhone(link: LinkState, phone: PairedPhone): Boolean =
    link.phoneAddress?.equals(phone.address, ignoreCase = true) ?: (link.phoneName != null && phone.name == link.phoneName)

@Composable
private fun choices(mode: HomeMode, ui: HomeUi, actions: HomeActions): List<Choice> {
    val link = ui.home.link
    val session = when (mode) {
        HomeMode.CONNECTED -> CardState.CONNECTED
        HomeMode.CONNECTING -> CardState.CONNECTING
        HomeMode.NOT_ANSWERING -> CardState.NOT_ANSWERING
        else -> null
    }
    val list = mutableListOf<Choice>()
    // The session's own card: back to the picture, or cancel while there is none yet.
    val own: () -> Unit = if (session == CardState.CONNECTED) actions::returnToProjection else actions::disconnect
    // A cable session's phone may not be a paired one: it still gets its card.
    if (session != null && ui.home.phones.none { sessionPhone(link, it) }) {
        list += Choice(link.phoneName?.let(::isolate) ?: link.engine?.let { engineName(it) }.orEmpty(), null, session,
            art = if (link.engine == Engine.CARPLAY) PhoneKind.IPHONE else PhoneKind.ANDROID, step = link.step, onClick = own)
    }
    // By name only: a card must not move because its phone's Bluetooth comes or goes.
    ui.home.phones.sortedBy { it.name.lowercase() }.forEach { phone ->
        val state = when {
            session != null && sessionPhone(link, phone) -> session
            session != null && phone.address.uppercase() in ui.home.missed -> CardState.MISSED
            else -> CardState.IDLE
        }
        list += Choice(isolate(phone.name), if (phone.cableOnly) stringResource(R.string.carlink_home_cable_phone) else phoneRuns(phone), state,
            phone.kind, step = link.step, onHold = actions::openPhones) {
            when {
                session != null && sessionPhone(link, phone) -> own()
                // A phone of unknown kind asks first (the Phones sheet's chooser).
                phone.kind == PhoneKind.UNKNOWN -> actions.openPhones()
                session != null -> actions.switchTo(phone)
                else -> actions.connect(phone)
            }
        }
    }
    if (session == null) {
        // A module stereo cannot list the phones paired with its module: a new one connects through it.
        if (ui.bluetoothViaModule) {
            list += Choice(stringResource(R.string.carlink_home_new_iphone), null, art = PhoneKind.IPHONE) { actions.connectNew(PhoneKind.IPHONE) }
            list += Choice(stringResource(R.string.carlink_home_new_android), null, art = PhoneKind.ANDROID) { actions.connectNew(PhoneKind.ANDROID) }
        }
        if (ui.connection.offersAndroidAutoOnScreen(mode.isIdle())) {
            list += Choice(stringResource(R.string.carlink_home_aa_on_screen), null, art = PhoneKind.ANDROID, onClick = actions::startSelf)
        }
    }
    return list
}

/** The card's second line: what its phone is doing, else what it starts. */
@Composable
private fun Choice.line(): String? = stateLine(state)?.let { stringResource(it) } ?: sub

internal fun stateLine(state: CardState): Int? = when (state) {
    CardState.IDLE -> null
    CardState.CONNECTING -> R.string.carlink_home_eyebrow_connecting
    CardState.NOT_ANSWERING -> R.string.carlink_home_not_answering
    CardState.MISSED -> R.string.carlink_home_missed
    CardState.CONNECTED -> R.string.carlink_home_eyebrow_connected
}

/** Also for the Android Auto window, which is not Compose (engine/ConnectingOverlay.kt). */
internal fun stateColor(state: CardState, c: FlowColors): Color = when (state) {
    CardState.CONNECTING -> c.accText
    CardState.NOT_ANSWERING -> c.warn
    CardState.CONNECTED -> c.ok
    else -> c.dim
}

/** "CarPlay" or "Android Auto": what [phone] starts. */
@Composable
internal fun phoneRuns(phone: PairedPhone): String =
    phone.kind.engine?.let { engineName(it) } ?: stringResource(R.string.carlink_home_kind_title)

/** The phones' cards; the same place for every card and button whether Home asks, connects or is connected. */
@Composable
private fun ChoosePhone(mode: HomeMode, ui: HomeUi, actions: HomeActions, primary: FocusRequester) {
    val s = flowSizes
    val choices = choices(mode, ui, actions)
    val connecting = mode == HomeMode.CONNECTING || mode == HomeMode.NOT_ANSWERING
    val add = if (ui.bluetoothViaModule) actions::openPhones else actions::pairPhone
    // Wheel and D-pad start on the session's phone, else the one used last.
    val first = choices.indexOfFirst { it.current }.takeIf { it >= 0 }
        ?: choices.indexOfFirst { it.name == ui.home.defaultPhone?.let { phone -> isolate(phone.name) } }.coerceAtLeast(0)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cards = cardLayout(maxWidth, maxHeight, s, CarLinkTokens.profile == UiProfile.CAR, choices.size)
        val title = @Composable {
            Text(stringResource(if (connecting) R.string.carlink_home_eyebrow_connecting else R.string.carlink_home_which_phone),
                style = flowTitle(if (cards != null) s.title else s.title * ROWS_TITLE), color = flowColors.fg,
                // Clear of the cog beside it.
                modifier = Modifier.padding(end = s.button).semantics { heading(); liveRegion = LiveRegionMode.Polite })
        }
        if (cards != null) {
            // Room inside the scrolling row for the focus ring around its cards.
            val ring = s.focusGap + 8.dp
            val scroll = rememberScrollState()
            // Only as far as needed: a connecting phone that already shows does not move the shelf.
            val seen = with(LocalDensity.current) { cards.scrollFor(first, maxWidth).let { it.start.roundToPx()..it.endInclusive.roundToPx() } }
            if (!cards.fits) LaunchedEffect(first, connecting) { if (connecting) scroll.animateScrollTo(scroll.value.coerceIn(seen)) }
            val beside = Modifier.padding(horizontal = cards.start)
            Column(Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(cards.gap, Alignment.CenterVertically)) {
                Box(beside) { title() }
                // A scrolling shelf runs to the edges of the window, so the phones past them show that there are more.
                Row(Modifier.focusGroup().then(if (cards.fits) Modifier else Modifier.horizontalScroll(scroll))
                    .padding(horizontal = cards.start, vertical = ring),
                    horizontalArrangement = Arrangement.spacedBy(cards.gap)) {
                    choices.forEachIndexed { i, choice ->
                        PhoneCard(choice, cards, if (i == first) Modifier.focusRequester(primary) else Modifier,
                            dimmed = connecting && !choice.current)
                    }
                    if (!connecting && cards.roomToAdd) AddCard(add, Modifier.size(cards.width * ADD_SHARE, cards.height))
                }
                // Kept when empty, so the cards stay where they are when a session starts or ends.
                Row(beside.heightIn(min = s.button * 0.8f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(s.gap)) { BelowCards(mode, ui, actions, Modifier.weight(1f, fill = false)) }
            }
        } else {
            // Upright, split screen or very low: the same phones as rows.
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = s.margin / 2, vertical = s.gap * 1.6f),
                verticalArrangement = Arrangement.spacedBy(s.gap * 0.8f)) {
                title()
                Spacer(Modifier.height(s.gap * 0.4f))
                choices.forEachIndexed { i, choice ->
                    PhoneRow(choice.name, choice.line(), choice.art, choice.onClick, if (i == first) Modifier.focusRequester(primary) else Modifier,
                        subColor = stateColor(choice.state, flowColors), onHold = choice.onHold,
                        onArt = if (choice.connecting) { size -> FillingLogo(choice, size, share = 0.7f) } else null)
                }
                if (!connecting) PhoneRow(stringResource(R.string.carlink_home_add_phone), null, null, add)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(s.gap), verticalArrangement = Arrangement.spacedBy(s.gap * 0.8f)) {
                    BelowCards(mode, ui, actions, Modifier)
                }
            }
        }
    }
}

/** Under the cards: Disconnect while connected; while connecting, only a sentence where the driver has to do something. */
@Composable
private fun BelowCards(mode: HomeMode, ui: HomeUi, actions: HomeActions, text: Modifier) {
    val s = flowSizes
    val link = ui.home.link
    val phone = isolate(link.phoneName ?: ui.home.defaultPhone?.name ?: link.engine?.let { engineName(it) }.orEmpty())
    if (mode == HomeMode.CONNECTED) {
        FlowButton(stringResource(R.string.carlink_home_disconnect), ButtonStyle.GHOST, actions::disconnect, compact = true)
        return
    }
    if (mode != HomeMode.CONNECTING && mode != HomeMode.NOT_ANSWERING) return
    val noPicture = link.notice?.kind == LinkNoticeKind.NO_PICTURE
    val help = when {
        noPicture -> noticeText(link)
        headUnitServer(ui) -> stringResource(R.string.carlink_home_server_waiting, phone)
        mode == HomeMode.NOT_ANSWERING -> notAnsweringHelp(link, phone)
        // Apps cannot open a phone's Bluetooth link; the driver connects it once (the Bluetooth button in the corner).
        androidWaiting(ui) && !sessionPhoneConnected(ui) -> stringResource(R.string.carlink_home_connecting_connect_bluetooth, phone)
        else -> null
    }
    // iOS 27: sound but no picture; Direct video output fixes it for some drivers. Nothing else on this screen turns it on.
    if (noPicture) FlowButton(stringResource(R.string.carlink_home_direct_video_action), ButtonStyle.GHOST, actions::turnOnDirectVideo, compact = true)
    help?.let { Text(it, text.widthIn(max = s.panelWidth * 2f), color = flowColors.dim, style = flowText(s.label).copy(lineBreak = LineBreak.Paragraph)) }
}

/** What to do on a phone that has not answered for a while. */
@Composable
private fun notAnsweringHelp(link: LinkState, phone: String): String = stringResource(when {
    link.transport == Transport.USB -> R.string.carlink_home_not_answering_body_usb
    link.engine == Engine.ANDROID_AUTO -> R.string.carlink_home_not_answering_body_android
    else -> R.string.carlink_home_not_answering_body_iphone
}, phone)

/**
 * Where the cards go in a window. Also for the Android Auto window (engine/ConnectingOverlay.kt), so the two match.
 * [roomToAdd]: the Add card fits too; [pad]: beside a card's words; [artWidth], [artHeight]: its phone.
 */
internal class CardLayout(val width: Dp, val height: Dp, val gap: Dp, val start: Dp, val fits: Boolean, val roomToAdd: Boolean,
                          val pad: Dp, val artWidth: Dp, val artHeight: Dp) {
    /** The scroll positions at which card [index] shows in full in a window [maxWidth] wide. */
    fun scrollFor(index: Int, maxWidth: Dp): ClosedRange<Dp> {
        val left = (width + gap) * index
        return (left + start * 2 + width - maxWidth).coerceIn(0.dp, left)..left
    }
}

/** The title over rows: a split screen has little room beside the two corner buttons. */
internal const val ROWS_TITLE = 0.72f

/**
 * Null: too narrow or low for cards; the phones are rows. Up to [SHELF_PHONES] phones share the width; with more the row
 * scrolls, and part of the next phone shows at the edge.
 */
internal fun cardLayout(maxWidth: Dp, maxHeight: Dp, s: FlowSizes, car: Boolean, count: Int): CardLayout? {
    val widest = if (car) 420.dp else if (maxWidth >= 1000.dp) 320.dp else 220.dp
    val narrowest = if (car) 176.dp else 136.dp
    val height = minOf(widest * 0.98f, maxHeight * 0.52f)
    if (maxWidth <= maxHeight || height < s.row * 2) return null
    val gap = s.gap * if (count > ADD_MAX_PHONES) 1f else 1.4f
    val room = maxWidth - s.margin * 2
    val add = count <= ADD_MAX_PHONES
    val shared = when {
        add -> (room - gap * count) / (count + ADD_SHARE)
        count <= SHELF_PHONES -> (room - gap * (count - 1)) / count
        // Runs to the window's right edge.
        else -> (room + s.margin - gap * SHELF_PHONES) / (SHELF_PHONES + PEEK)
    }
    val width = shared.coerceIn(narrowest, widest)
    val content = if (add) (width + gap) * count + width * ADD_SHARE else (width + gap) * count - gap
    val fits = count <= SHELF_PHONES && content <= room + 1.dp
    val text = s.gap * 1.3f + s.heading.value.dp * 1.3f + s.label.value.dp * 1.3f + 4.dp
    return CardLayout(width, height, gap, if (fits) (maxWidth - content) / 2 else s.margin, fits, add,
        pad = minOf(s.gap * 1.5f, width * 0.08f), artWidth = minOf(width * 0.64f, widest * 0.5f),
        artHeight = (height - text - s.gap * 1.3f).coerceAtLeast(0.dp))
}

/** More phones than this take the Add card's place; the Bluetooth button in the corner pairs one too. */
private const val ADD_MAX_PHONES = 3
/** More phones than this scroll. */
private const val SHELF_PHONES = 4
/** How much of the next phone shows. */
private const val PEEK = 0.4f

/** The Add card's width, as a share of a phone's. */
private const val ADD_SHARE = 0.58f

@Composable
private fun PhoneCard(choice: Choice, layout: CardLayout, focus: Modifier, dimmed: Boolean) {
    val c = flowColors
    val s = flowSizes
    val shape = RoundedCornerShape(s.panelRadius * 1.4f)
    Box(
        Modifier.size(layout.width, layout.height).then(focus).flowFocus(shape).clip(shape).background(if (choice.connecting) c.hi else c.panel)
            .then(if (c.dark) Modifier else Modifier.border(1.dp, c.line, shape))
            .combinedClickable(role = Role.Button, onClickLabel = if (choice.connecting) stringResource(R.string.carlink_home_cancel) else null,
                onLongClick = choice.onHold, onClick = choice.onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Box(Modifier.align(Alignment.BottomCenter).size(layout.artWidth, layout.artHeight), contentAlignment = Alignment.Center) {
            // While one phone connects the others step back.
            PhoneArt(choice.art ?: PhoneKind.UNKNOWN, Modifier.fillMaxSize().graphicsLayer { alpha = if (dimmed) DIMMED else 1f },
                cropped = true, mark = !choice.connecting)
            if (choice.connecting) FillingLogo(choice, Modifier.fillMaxSize())
        }
        val line = choice.line()
        if (choice.connecting) Icon(painterResource(R.drawable.carlink_ic_close), null, tint = c.dim,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = layout.pad, top = s.gap * 1.3f + CROSS_DROP).size(s.icon))
        Column(Modifier.padding(start = layout.pad, end = if (choice.connecting) layout.pad + s.icon else layout.pad, top = s.gap * 1.3f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(choice.name, style = flowText(s.heading, FontWeight.Medium), color = c.fg, maxLines = if (line == null) 2 else 1,
                overflow = TextOverflow.Ellipsis)
            if (line != null) Text(line, style = flowText(s.label), color = stateColor(choice.state, c), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The other phones' pictures while one connects. */
internal const val DIMMED = 0.45f

/** Puts the cross level with the phone's name. */
internal val CROSS_DROP = 3.dp

@Composable
private fun AddCard(onClick: () -> Unit, modifier: Modifier) {
    val c = flowColors
    val s = flowSizes
    val shape = RoundedCornerShape(s.panelRadius * 1.4f)
    Column(modifier.flowFocus(shape).clip(shape).border(1.5.dp, c.line, shape).clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(s.gap * 0.7f, Alignment.CenterVertically)) {
        Icon(painterResource(R.drawable.carlink_ic_add), null, Modifier.size(s.icon * 1.6f), tint = c.dim)
        Text(stringResource(R.string.carlink_home_add_phone), style = flowText(s.label), color = c.dim, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp))
    }
}

/** A phone as a row: its picture, name and one quiet line. No [onClick]: greyed out. [art] null: Add phone. Also the floating button's list. */
/** [onArt]: the row's phone is connecting; drawn on its picture, and a cross says that a tap cancels. */
@Composable
internal fun PhoneRow(name: String, sub: String?, art: PhoneKind?, onClick: (() -> Unit)?, modifier: Modifier = Modifier,
                      subColor: Color = flowColors.dim, onHold: (() -> Unit)? = null, onArt: (@Composable (Modifier) -> Unit)? = null) {
    val c = flowColors
    val s = flowSizes
    val shape = RoundedCornerShape(s.panelRadius)
    Row(
        modifier.fillMaxWidth().heightIn(min = s.row * 1.15f)
            .then(if (onClick != null) Modifier.flowFocus(shape).clip(shape).background(c.hi)
                .combinedClickable(role = Role.Button, onLongClick = onHold, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = s.gap, vertical = s.gap * 0.6f),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(s.gap),
    ) {
        Box(Modifier.width(s.row * 0.42f), contentAlignment = Alignment.Center) {
            val size = Modifier.size(s.row * 0.38f, s.row * 0.7f)
            if (art != null) PhoneArt(art, size.graphicsLayer { alpha = if (onClick == null) 0.35f else 1f }, mark = onArt == null)
            else Icon(painterResource(R.drawable.carlink_ic_add), null, Modifier.size(s.icon * 1.2f), tint = c.dim)
            onArt?.invoke(size)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = flowText(s.body, FontWeight.Medium), color = if (onClick == null) c.faint else c.fg, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = flowText(s.label), color = if (onClick == null) c.faint else subColor, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if (onArt != null) Icon(painterResource(R.drawable.carlink_ic_close), null, Modifier.size(s.icon), tint = c.dim)
    }
}

/** A plain drawing of the phone: an iPhone-like or an Android-like front. [cropped]: its lower part runs out of the picture. */
@Composable
internal fun PhoneArt(kind: PhoneKind, modifier: Modifier, cropped: Boolean = false, mark: Boolean = true) {
    val dark = flowColors.dark
    Canvas(modifier.clipToBounds()) { drawIntoCanvas { drawPhoneArt(it.nativeCanvas, size.width, size.height, kind, dark, cropped, mark) } }
}

/** [PhoneArt] on a plain canvas ([mark]: the faint logo on its screen): also for the Android Auto window, which is not Compose (engine/ConnectingOverlay.kt). */
internal fun drawPhoneArt(canvas: android.graphics.Canvas, w: Float, height: Float, kind: PhoneKind, dark: Boolean, cropped: Boolean, mark: Boolean) {
    val edge = if (dark) 0xFF45454C.toInt() else 0xFFB9B9BE.toInt()
    val screen = when (kind) {
        PhoneKind.IPHONE -> 0xFF4FC3C9.toInt() to 0xFF175A78.toInt()
        PhoneKind.ANDROID -> 0xFF5B8CFF.toInt() to 0xFF1F3FAE.toInt()
        PhoneKind.UNKNOWN -> 0xFF8A8A92.toInt() to 0xFF4A4A52.toInt()
    }
    val bezel = 0xFF08080A.toInt()
    val h = if (cropped) maxOf(height * 1.3f, w * 1.9f) else height
    val radius = w * if (kind == PhoneKind.IPHONE) 0.2f else 0.11f
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    fun body(inset: Float) = canvas.drawRoundRect(inset, inset, w - inset, h - inset, radius - inset, radius - inset, paint)
    paint.color = edge
    body(0f)
    paint.color = bezel
    body(w * 0.016f)
    paint.shader = android.graphics.LinearGradient(0f, 0f, w, height, screen.first, screen.second, android.graphics.Shader.TileMode.CLAMP)
    body(w * 0.05f)
    paint.shader = null
    when (kind) {
        PhoneKind.IPHONE -> canvas.drawRoundRect(w * 0.355f, w * 0.1f, w * 0.645f, w * 0.185f, w * 0.043f, w * 0.043f, paint)
        PhoneKind.ANDROID -> canvas.drawCircle(w / 2, w * 0.13f, w * 0.032f, paint)
        PhoneKind.UNKNOWN -> Unit
    }
    if (mark) drawFaintLogo(canvas, w, height, kind)
}

// --- Connecting --------------------------------------------------------------------------------

/** The connecting phone's logo, filling up as the connection gets on ([FillLevel]). */
@Composable
private fun FillingLogo(choice: Choice, modifier: Modifier, share: Float = 0.5f) {
    val silent = choice.state == CardState.NOT_ANSWERING
    val fill = remember(choice.name) { FillLevel(choice.step) }
    val frame = remember { mutableLongStateOf(0L) }
    // The frame clock: Android Auto's window carries on with the same wave.
    if (!LocalReduceMotion.current) LaunchedEffect(Unit) { while (true) withInfiniteAnimationFrameMillis { frame.longValue = it } }
    Canvas(modifier) {
        val now = frame.longValue
        val level = if (now == 0L) FillLevel.target(choice.step, 0, silent) else fill.at(now, choice.step, silent)
        drawIntoCanvas {
            drawFillingLogo(it.nativeCanvas, size.width, size.height, choice.art ?: PhoneKind.UNKNOWN, level, if (now == 0L) null else FillLevel.wave(now), share)
        }
    }
}

// --- Something is in the way -------------------------------------------------------------------

/** One short statement, its sentence, and what to do about it. */
@Composable
private fun Message(mode: HomeMode, ui: HomeUi, actions: HomeActions, local: HomeLocal, primary: FocusRequester) {
    val (title, body) = messageCopy(mode, ui)
    val buttons = messageActions(mode, ui, actions, local)
    Centered {
        Title(title, scale = if (title.length > 30) 0.8f else 1f)
        Body(body)
        Spacer(Modifier.height(flowSizes.gap * 1.8f))
        Buttons {
            buttons.forEachIndexed { i, it ->
                FlowButton(it.text, if (i == 0) ButtonStyle.SOLID else ButtonStyle.GHOST, it.onClick,
                    if (i == 0) Modifier.focusRequester(primary) else Modifier)
            }
        }
    }
}

/** Content in the middle of the window; a window too low for it scrolls. */
@Composable
private fun Centered(content: @Composable () -> Unit) {
    val s = flowSizes
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
            .padding(horizontal = s.margin / 2, vertical = s.gap * 1.5f),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { content() }
    }
}

@Composable
private fun Title(text: String, scale: Float) = Text(text, textAlign = TextAlign.Center, color = flowColors.fg,
    style = flowTitle(flowSizes.title * scale).copy(lineBreak = LineBreak.Heading),
    // Clear of the cog in the corner.
    modifier = Modifier.padding(horizontal = flowSizes.button * 0.6f).semantics { heading(); liveRegion = LiveRegionMode.Polite })

@Composable
private fun Body(text: String) {
    val s = flowSizes
    Text(text, Modifier.padding(top = s.gap * 0.8f).widthIn(max = s.panelWidth * 1.7f), textAlign = TextAlign.Center, color = flowColors.dim,
        style = flowText(if (text.length > LONG_BODY) s.label else s.body, line = 1.45f).copy(lineBreak = LineBreak.Paragraph))
}

/** A sentence longer than this is set at the smallest size. */
private const val LONG_BODY = 150

@Composable
private fun Buttons(content: @Composable () -> Unit) {
    val s = flowSizes
    FlowRow(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(s.gap, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(s.gap)) { content() }
}

/** One button: what it says and does. */
private class HeroAction(val text: String, val onClick: () -> Unit)

/** Problems whose "Use Wi-Fi Direct" fix also connects again. */
private val WIFI_RETRY_PROBLEMS = setOf(LinkProblem.PHONE_REFUSED_WIFI, LinkProblem.PHONE_NEVER_REACHED_CAR,
    LinkProblem.PHONE_DID_NOT_JOIN, LinkProblem.CAR_WIFI_SETUP_FAILED)

/** The message's buttons: the fix first, then the quiet ones. */
@Composable
private fun messageActions(mode: HomeMode, ui: HomeUi, actions: HomeActions, local: HomeLocal): List<HeroAction> = when (mode) {
    HomeMode.PERMISSION -> listOf(HeroAction(stringResource(R.string.carlink_home_permission_action), actions::requestPermissions))
    // Android's one-tap "turn on Bluetooth" dialog, not its settings page.
    HomeMode.BLUETOOTH_OFF -> listOf(HeroAction(stringResource(R.string.carlink_home_bt_off_action)) { actions.fix(LinkProblem.BLUETOOTH_OFF) })
    HomeMode.CABLE_ONLY -> listOf(HeroAction(stringResource(R.string.carlink_home_how_to_connect), local.cableHelp))
    HomeMode.FAILED -> splitFailureActions(failureActionsFor(ui)).first.mapNotNull { failureAction(it, ui, actions, local) }
    else -> listOf(HeroAction(stringResource(R.string.carlink_home_pair_action), actions::pairPhone))
}

@Composable
internal fun failureActionsFor(ui: HomeUi): List<FailureAction> =
    failureActions(ui.home.link.problem, ui.home.link.path ?: ui.network?.path, wifiDirectHere(),
        failedPhone(ui) != null && offersRepair(ui.home.link), otherWifiKnown = wifiMismatch(ui.network) != null,
        directBlocked = wifiDirectCrashesStereo())

/** What a failure action says and does. */
@Composable
private fun failureAction(action: FailureAction, ui: HomeUi, actions: HomeActions, local: HomeLocal): HeroAction? {
    val problem = ui.home.link.problem
    val context = LocalContext.current
    return when (action) {
        FailureAction.ONE_TAP_FIX -> oneTapFix(problem)?.let { (label, _) -> HeroAction(stringResource(label)) { problem?.let(actions::fix) } }
        FailureAction.USE_DIRECT -> HeroAction(stringResource(R.string.carlink_home_fix_use_direct)) {
            // Refused / never reached: the fix also connects again.
            if (problem in WIFI_RETRY_PROBLEMS && problem != null) actions.fix(problem)
            else actions.setConnectionMethod(ConnectionMethod.WIFI_DIRECT)
        }
        FailureAction.TRY_DIRECT_AGAIN -> HeroAction(stringResource(R.string.carlink_diag_p2p_try_again)) {
            com.carlink.core.connection.WifiDirectCrashGuard.tryAgain(context)
            actions.retry()
        }
        // Never given: ask for it right here; saving connects again.
        FailureAction.ENTER_WIFI -> HeroAction(stringResource(R.string.carlink_home_same_wifi_enter), local.wifiPassword)
        FailureAction.PAIR -> HeroAction(stringResource(R.string.carlink_home_pair_action), actions::pairPhone)
        FailureAction.BLUETOOTH_SETTINGS -> HeroAction(stringResource(R.string.carlink_home_open_bluetooth_settings), actions::openBluetoothSettings)
        // Coming back from Android Auto's settings tries again by itself (rememberProblemFix).
        FailureAction.AA_SETTINGS -> HeroAction(stringResource(R.string.carlink_home_open_aa_settings)) { problem?.let(actions::fix) }
        FailureAction.CABLE_HELP -> HeroAction(stringResource(R.string.carlink_home_how_to_connect), local.cableHelp)
        // Home's Bluetooth chip sheet; the pick re-checks the blocked start (CarLinkViewModel.setUseAndroidBluetooth).
        FailureAction.SCREEN_BLUETOOTH -> HeroAction(stringResource(R.string.carlink_home_use_screen_bt), actions::chooseBluetooth)
        FailureAction.REPAIR -> HeroAction(stringResource(R.string.carlink_repair_action), local.repair)
        FailureAction.RETRY -> HeroAction(stringResource(R.string.carlink_home_try_again), actions::retry)
        FailureAction.DIAGNOSTICS -> HeroAction(stringResource(R.string.carlink_home_diagnostics)) { actions.navigate(Route.DIAGNOSTICS) }
        FailureAction.DISMISS -> HeroAction(stringResource(if (ui.home.phones.isEmpty()) R.string.carlink_home_back
            else R.string.carlink_home_another_phone), actions::dismissFailure)
        // The dialog opens with this network's name filled in (HomeContent); the driver types its password.
        FailureAction.USE_CURRENT_WIFI -> wifiMismatch(ui.network)?.let { (joined, _) ->
            HeroAction(stringResource(R.string.carlink_home_use_wifi_instead, isolate(joined)), local.wifiPassword) }
    }
}
