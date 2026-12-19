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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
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
import com.carlink.core.core.PhoneKind
import com.carlink.core.detect.PairedPhone
import com.carlink.core.settings.ConnectionMethod

/** What Home opens itself: its dialogs (state hoisted to [HomeContent]). */
internal class HomeLocal(
    val cableHelp: () -> Unit = {},
    val wifiPassword: () -> Unit = {},
    val repair: () -> Unit = {},
)

/**
 * Home: one thing at a time. "Which phone?" with a card per phone, a spinner while one connects, or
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
            mode == HomeMode.CONNECTING -> Connecting(ui, actions, primary)
            mode.choosesPhone(ui) -> ChoosePhone(mode, ui, actions, primary)
            else -> Message(mode, ui, actions, local, primary)
        }
        Row(Modifier.align(Alignment.TopEnd).padding(s.gap)) {
            PairButton(actions::openBluetoothSettings)
            SettingsCog({ actions.navigate(Route.SETTINGS) })
        }
    }
}

/** Whether Home asks "Which phone?": a phone to choose is known, or connects through the stereo's module without being known. */
internal fun HomeMode.choosesPhone(ui: HomeUi): Boolean = when (this) {
    HomeMode.CONNECTED, HomeMode.READY_PHONE -> true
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

/** One card: a phone, or another way to start ([art] null). */
private class Choice(val name: String, val sub: String?, val connected: Boolean = false, val art: PhoneKind? = null,
                     val onHold: (() -> Unit)? = null, val onClick: () -> Unit)

@Composable
private fun choices(mode: HomeMode, ui: HomeUi, actions: HomeActions): List<Choice> {
    val link = ui.home.link
    val connected = mode == HomeMode.CONNECTED
    val list = mutableListOf<Choice>()
    // A cable session's phone may not be a paired one: it still gets its card.
    if (connected && ui.home.phones.none { it.name == link.phoneName }) {
        list += Choice(link.phoneName?.let(::isolate) ?: link.engine?.let { engineName(it) }.orEmpty(), null, connected = true,
            art = if (link.engine == Engine.CARPLAY) PhoneKind.IPHONE else PhoneKind.ANDROID, onClick = actions::returnToProjection)
    }
    ui.home.phones.forEach { phone ->
        val current = connected && phone.name == link.phoneName
        list += Choice(isolate(phone.name), phoneRuns(phone), current, phone.kind, onHold = actions::openPhones) {
            when {
                current -> actions.returnToProjection()
                // A phone of unknown kind asks first (the Phones sheet's chooser).
                phone.kind == PhoneKind.UNKNOWN -> actions.openPhones()
                connected -> actions.switchTo(phone)
                else -> actions.connect(phone)
            }
        }
    }
    if (!connected) {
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

/** "CarPlay" or "Android Auto": what [phone] starts. */
@Composable
internal fun phoneRuns(phone: PairedPhone): String =
    phone.kind.engine?.let { engineName(it) } ?: stringResource(R.string.carlink_home_kind_title)

@Composable
private fun ChoosePhone(mode: HomeMode, ui: HomeUi, actions: HomeActions, primary: FocusRequester) {
    val s = flowSizes
    val car = CarLinkTokens.profile == UiProfile.CAR
    val choices = choices(mode, ui, actions)
    val add = if (ui.bluetoothViaModule) actions::openPhones else actions::pairPhone
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cardWidth = if (car) 420.dp else if (maxWidth >= 1000.dp) 320.dp else 220.dp
        val cardHeight = minOf(cardWidth * 0.98f, maxHeight * 0.52f)
        val title = @Composable {
            Text(stringResource(R.string.carlink_home_which_phone), style = flowTitle(s.title), color = flowColors.fg,
                // Clear of the cog beside it.
                modifier = Modifier.padding(end = s.button).semantics { heading() })
        }
        val disconnect = @Composable {
            if (mode == HomeMode.CONNECTED) FlowButton(stringResource(R.string.carlink_home_disconnect), ButtonStyle.GHOST,
                actions::disconnect, compact = true)
        }
        if (maxWidth > maxHeight && cardHeight >= s.row * 2) {
            val gap = s.gap * 1.4f
            val content = (cardWidth + gap) * choices.size + cardWidth * ADD_SHARE
            // Room inside the scrolling row for the focus ring around its cards.
            val ring = s.focusGap + 8.dp
            val fits = content <= maxWidth - s.margin * 2
            Column(Modifier.fillMaxSize().padding(horizontal = if (fits) (maxWidth - content) / 2 - ring else s.margin - ring),
                verticalArrangement = Arrangement.spacedBy(s.gap * 1.4f, Alignment.CenterVertically)) {
                Box(Modifier.padding(start = ring)) { title() }
                Row(Modifier.focusGroup().then(if (fits) Modifier else Modifier.horizontalScroll(rememberScrollState())).padding(ring),
                    horizontalArrangement = Arrangement.spacedBy(gap)) {
                    choices.forEachIndexed { i, choice ->
                        PhoneCard(choice, Modifier.size(cardWidth, cardHeight), if (i == 0) Modifier.focusRequester(primary) else Modifier)
                    }
                    AddCard(add, Modifier.size(cardWidth * ADD_SHARE, cardHeight))
                }
                Box(Modifier.padding(start = ring)) { disconnect() }
            }
        } else {
            // Upright, split screen or very low: the same phones as rows.
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = s.margin / 2, vertical = s.gap * 1.6f),
                verticalArrangement = Arrangement.spacedBy(s.gap * 0.8f)) {
                title()
                Spacer(Modifier.height(s.gap * 0.4f))
                choices.forEachIndexed { i, choice ->
                    PhoneRow(choice.name, if (choice.connected) stringResource(R.string.carlink_home_eyebrow_connected) else choice.sub,
                        choice.art, choice.onClick, if (i == 0) Modifier.focusRequester(primary) else Modifier,
                        subColor = if (choice.connected) flowColors.ok else flowColors.dim, onHold = choice.onHold)
                }
                PhoneRow(stringResource(R.string.carlink_home_add_phone), null, null, add)
                disconnect()
            }
        }
    }
}

/** The Add card's width, as a share of a phone's. */
private const val ADD_SHARE = 0.58f

@Composable
private fun PhoneCard(choice: Choice, size: Modifier, focus: Modifier) {
    val c = flowColors
    val s = flowSizes
    val shape = RoundedCornerShape(s.panelRadius * 1.4f)
    Box(
        size.then(focus).flowFocus(shape).clip(shape).background(c.panel).then(if (c.dark) Modifier else Modifier.border(1.dp, c.line, shape))
            .combinedClickable(role = Role.Button, onLongClick = choice.onHold, onClick = choice.onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val text = s.gap * 1.3f + s.heading.value.dp * 1.3f + s.label.value.dp * 1.3f + 4.dp
            PhoneArt(choice.art ?: PhoneKind.UNKNOWN, Modifier.align(Alignment.BottomCenter)
                .size(maxWidth * 0.5f, (maxHeight - text - s.gap * 1.3f).coerceAtLeast(0.dp)), cropped = true)
        }
        Column(Modifier.padding(horizontal = s.gap * 1.5f, vertical = s.gap * 1.3f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(choice.name, style = flowText(s.heading, FontWeight.Medium), color = c.fg, maxLines = if (choice.sub == null) 2 else 1,
                overflow = TextOverflow.Ellipsis)
            if (choice.connected) Text(stringResource(R.string.carlink_home_eyebrow_connected), style = flowText(s.label), color = c.ok)
            else if (choice.sub != null) Text(choice.sub, style = flowText(s.label), color = c.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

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
@Composable
internal fun PhoneRow(name: String, sub: String?, art: PhoneKind?, onClick: (() -> Unit)?, modifier: Modifier = Modifier,
                      subColor: Color = flowColors.dim, onHold: (() -> Unit)? = null) {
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
            if (art != null) PhoneArt(art, Modifier.size(s.row * 0.38f, s.row * 0.7f).graphicsLayer { alpha = if (onClick == null) 0.35f else 1f })
            else Icon(painterResource(R.drawable.carlink_ic_add), null, Modifier.size(s.icon * 1.2f), tint = c.dim)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = flowText(s.body, FontWeight.Medium), color = if (onClick == null) c.faint else c.fg, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = flowText(s.label), color = if (onClick == null) c.faint else subColor, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A plain drawing of the phone: an iPhone-like or an Android-like front. [cropped]: its lower part runs out of the picture. */
@Composable
internal fun PhoneArt(kind: PhoneKind, modifier: Modifier, cropped: Boolean = false) {
    val edge = if (flowColors.dark) Color(0xFF45454C) else Color(0xFFB9B9BE)
    val screen = when (kind) {
        PhoneKind.IPHONE -> listOf(Color(0xFF4FC3C9), Color(0xFF175A78))
        PhoneKind.ANDROID -> listOf(Color(0xFF5B8CFF), Color(0xFF1F3FAE))
        PhoneKind.UNKNOWN -> listOf(Color(0xFF8A8A92), Color(0xFF4A4A52))
    }
    val bezel = Color(0xFF08080A)
    Canvas(modifier.clipToBounds()) {
        val w = size.width
        val h = if (cropped) maxOf(size.height * 1.3f, w * 1.9f) else size.height
        val radius = w * if (kind == PhoneKind.IPHONE) 0.2f else 0.11f
        fun body(inset: Float, brush: Brush) = drawRoundRect(brush, Offset(inset, inset), Size(w - 2 * inset, h - 2 * inset),
            CornerRadius(radius - inset))
        body(0f, Brush.linearGradient(listOf(edge, edge)))
        body(w * 0.016f, Brush.linearGradient(listOf(bezel, bezel)))
        body(w * 0.05f, Brush.linearGradient(screen, Offset.Zero, Offset(w, size.height)))
        when (kind) {
            PhoneKind.IPHONE -> drawRoundRect(bezel, Offset(w * 0.355f, w * 0.1f), Size(w * 0.29f, w * 0.085f), CornerRadius(w * 0.043f))
            PhoneKind.ANDROID -> drawCircle(bezel, w * 0.032f, Offset(w / 2, w * 0.13f))
            PhoneKind.UNKNOWN -> Unit
        }
    }
}

// --- Connecting --------------------------------------------------------------------------------

/** A spinner, the phone's name and Cancel; one more line and button only where the driver has to do something. */
@Composable
private fun Connecting(ui: HomeUi, actions: HomeActions, primary: FocusRequester) {
    val s = flowSizes
    val link = ui.home.link
    val phone = isolate(link.phoneName ?: ui.home.defaultPhone?.name ?: link.engine?.let { engineName(it) }.orEmpty())
    val (help, fix) = when {
        // iOS 27: sound but no picture; Direct video output fixes it for some drivers.
        link.notice?.kind == LinkNoticeKind.NO_PICTURE -> noticeText(link) to
            HeroAction(stringResource(R.string.carlink_home_direct_video_action), actions::turnOnDirectVideo)
        headUnitServer(ui) -> stringResource(R.string.carlink_home_server_waiting, phone) to null
        // Apps cannot open a phone's Bluetooth link; the driver connects it once.
        androidWaiting(ui) && !sessionPhoneConnected(ui) -> stringResource(R.string.carlink_home_connecting_connect_bluetooth, phone) to
            HeroAction(stringResource(R.string.carlink_home_bluetooth_settings), actions::openBluetoothSettings)
        else -> null to null
    }
    Centered {
        Spinner(s.button * 1.15f)
        Spacer(Modifier.height(s.gap * 1.8f))
        Title(stringResource(R.string.carlink_home_connecting_to, phone), scale = 0.75f)
        help?.let { Body(it) }
        Spacer(Modifier.height(s.gap * 1.8f))
        Buttons {
            fix?.let { FlowButton(it.text, ButtonStyle.SOLID, it.onClick, Modifier.focusRequester(primary)) }
            FlowButton(stringResource(R.string.carlink_home_cancel), ButtonStyle.GHOST, actions::disconnect,
                if (fix == null) Modifier.focusRequester(primary) else Modifier)
        }
    }
}

/** Degrees at [millis] of the frame clock: one turn a second. */
internal fun spinnerTurn(millis: Long): Float = millis % 1_000 * 0.36f

@Composable
private fun Spinner(size: Dp) {
    val c = flowColors
    // From the frame clock, not from when the spinner appeared: Android Auto's window carries on at the same angle.
    val turn = remember { mutableFloatStateOf(0f) }
    if (!LocalReduceMotion.current) LaunchedEffect(Unit) { while (true) withInfiniteAnimationFrameMillis { turn.floatValue = spinnerTurn(it) } }
    Canvas(Modifier.size(size).graphicsLayer { rotationZ = turn.floatValue }) {
        val stroke = Stroke(this.size.width * 0.055f, cap = StrokeCap.Round)
        val inset = stroke.width / 2
        val box = Size(this.size.width - stroke.width, this.size.height - stroke.width)
        drawArc(c.line, 0f, 360f, false, Offset(inset, inset), box, style = stroke)
        drawArc(c.accText, -90f, 90f, false, Offset(inset, inset), box, style = stroke)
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
    // The session still runs: Try again restarts it, Cancel ends it.
    HomeMode.NOT_ANSWERING -> listOf(HeroAction(stringResource(R.string.carlink_home_try_again), actions::retry),
        HeroAction(stringResource(R.string.carlink_home_cancel), actions::disconnect))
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
