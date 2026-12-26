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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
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
import com.carlink.app.ui.flow.FlowColors
import com.carlink.app.ui.flow.FlowSizes
import com.carlink.app.ui.flow.flowColors
import com.carlink.app.ui.flow.flowFocus
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.flow.flowText
import com.carlink.app.ui.flow.flowTitle
import com.carlink.app.ui.offersAndroidAutoOnScreen
import com.carlink.app.ui.premium.GlassSheet
import com.carlink.app.ui.premium.SheetHeader
import com.carlink.app.ui.settings.GlassGroup
import com.carlink.app.ui.settings.GroupDivider
import com.carlink.app.ui.settings.LinkRow
import com.carlink.app.ui.theme.CarLinkTokens
import com.carlink.app.ui.theme.LocalReduceMotion
import com.carlink.app.ui.theme.UiProfile
import com.carlink.core.connection.PairingSession
import com.carlink.core.connection.SessionRequest
import com.carlink.core.core.Engine
import com.carlink.core.core.LinkNoticeKind
import com.carlink.core.core.LinkProblem
import com.carlink.core.core.LinkStage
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
    /** The long version of what a card says, and everything else that can be done about it. */
    val help: () -> Unit = {},
)

/**
 * Home: a title and a shelf of cards that never move. What is happening, and what the driver has to do about it, shows on
 * the card it is about: its outline, its words and the button on its phone. Everything else is behind the cog.
 */
@Composable
internal fun FlowHome(ui: HomeUi, actions: HomeActions, local: HomeLocal) {
    val s = flowSizes
    val mode = homeMode(ui.home, ui.permissionsNeeded, ui.cableOnly, ui.bluetoothViaModule)
    val primary = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current.inputMode
    // Wheel and D-pad start on the state's next step; touch never shows a ring.
    LaunchedEffect(mode, ui.asksToSwitch, ui.adding != null, inputMode) { if (inputMode == InputMode.Keyboard) runCatching { primary.requestFocus() } }

    Box(Modifier.fillMaxSize().background(flowColors.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Stage(mode, ui, choices(mode, ui, actions, local), addChoice(mode, ui, actions, local), primary)
        Row(Modifier.align(Alignment.TopEnd).padding(s.gap)) {
            PairButton(actions::openBluetoothSettings)
            SettingsCog({ actions.navigate(Route.SETTINGS) }, ui.updating)
        }
    }
}

/** The cog that opens Settings (Home's corner, and the floating button's list). [updating]: a ring around it ([HomeUi.updating]). */
@Composable
internal fun SettingsCog(onClick: () -> Unit, updating: Float? = null) = Box(contentAlignment = Alignment.Center) {
    CornerButton(R.drawable.carlink_ic_settings, stringResource(if (updating == null) R.string.carlink_home_settings else R.string.carlink_home_settings_updating), onClick)
    if (updating != null) {
        val size = Modifier.size(flowSizes.button * 0.68f)
        val c = flowColors
        if (updating >= 0f) CircularProgressIndicator({ updating }, size, color = c.accText, trackColor = c.line, strokeWidth = 3.dp)
        else CircularProgressIndicator(size, color = c.accText, trackColor = c.line, strokeWidth = 3.dp)
    }
}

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

// --- What each card says -----------------------------------------------------------------------

/** What a card's phone is doing. */
internal enum class CardState {
    IDLE, CONNECTING, NOT_ANSWERING, MISSED, CONNECTED, FAILED,
    /** It cannot connect before the driver allows or turns on something. */
    BLOCKED,
    /** A question about it: switch to it, connect it. */
    ASKS;

    /** A session is starting for it: its logo fills up. */
    val connecting get() = this == CONNECTING || this == NOT_ANSWERING
    /** The one card the screen is about. */
    val active get() = this != IDLE && this != MISSED
    /** The other cards step back while this one is busy; after a failure any phone is as good as this one. */
    val dimsOthers get() = connecting || this == ASKS
}

/** A button: what it says and does. */
internal class CardAction(val text: String, val onClick: () -> Unit)

/** The corner of a card. [onClick] null: only a picture of what a tap on the card does. */
private class Corner(val icon: Int, val label: Int, val onClick: (() -> Unit)?)

/** What a card shows besides its name. [action]: the button on its phone; a tap anywhere on the card does the same. */
private class Said(val state: CardState, val line: String?, val message: String? = null, val action: CardAction? = null,
                   val corner: Corner? = null, val step: Int = 0,
                   /** A question with more than one answer: a button each. */
                   val answers: List<CardAction> = emptyList())

/** One card: a phone, or another way to start ([art] null: Add phone). */
private class Choice(val name: String, val said: Said, val art: PhoneKind?, val onHold: (() -> Unit)? = null, val onClick: () -> Unit) {
    val state get() = said.state
}

/** [phone] is the session's: by its address, or by its name on a cable (no Bluetooth address). */
internal fun sessionPhone(link: LinkState, phone: PairedPhone): Boolean =
    link.phoneAddress?.equals(phone.address, ignoreCase = true) ?: (link.phoneName != null && phone.name == link.phoneName)

@Composable
private fun stateLine(state: CardState): String? = when (state) {
    CardState.CONNECTING -> R.string.carlink_home_eyebrow_connecting
    CardState.NOT_ANSWERING -> R.string.carlink_home_not_answering
    CardState.MISSED -> R.string.carlink_home_missed
    CardState.CONNECTED -> R.string.carlink_home_eyebrow_connected
    CardState.FAILED -> R.string.carlink_home_did_not_connect
    CardState.IDLE, CardState.BLOCKED, CardState.ASKS -> null
}?.let { stringResource(it) }

private fun stateColor(state: CardState, c: FlowColors): Color = when (state) {
    CardState.CONNECTING, CardState.ASKS -> c.accText
    CardState.NOT_ANSWERING, CardState.BLOCKED -> c.warn
    CardState.CONNECTED -> c.ok
    CardState.FAILED -> c.err
    CardState.IDLE, CardState.MISSED -> c.dim
}

/** "CarPlay" or "Android Auto": what [phone] starts. */
@Composable
internal fun phoneRuns(phone: PairedPhone): String =
    phone.kind.engine?.let { engineName(it) } ?: stringResource(R.string.carlink_home_kind_title)

/** What the session's own card says, or null while there is none. */
@Composable
private fun sessionSaid(mode: HomeMode, ui: HomeUi, actions: HomeActions, local: HomeLocal): Said? {
    val link = ui.home.link
    val cancel = Corner(R.drawable.carlink_ic_close, R.string.carlink_home_cancel, actions::disconnect)
    val help = Corner(R.drawable.carlink_ic_help, R.string.carlink_home_help, local.help)
    return when (mode) {
        HomeMode.CONNECTED -> Said(CardState.CONNECTED, stateLine(CardState.CONNECTED),
            // The question about another phone has the only button.
            action = CardAction(stringResource(R.string.carlink_home_open), actions::returnToProjection).takeIf { !ui.asksToSwitch },
            corner = Corner(R.drawable.carlink_ic_close, R.string.carlink_home_disconnect, actions::disconnect), step = link.step)
        HomeMode.CONNECTING, HomeMode.NOT_ANSWERING -> {
            val state = if (mode == HomeMode.CONNECTING) CardState.CONNECTING else CardState.NOT_ANSWERING
            val line = stateLine(state)
            when {
                // iOS 27: sound but no picture; Direct video output fixes it for some drivers. Nothing else on this screen turns it on.
                link.notice?.kind == LinkNoticeKind.NO_PICTURE -> Said(state, line, noticeText(link),
                    CardAction(stringResource(R.string.carlink_home_direct_video_action), actions::turnOnDirectVideo), cancel, link.step)
                headUnitServer(ui) -> Said(state, line, stringResource(R.string.carlink_home_say_server), corner = help, step = link.step)
                // Apps cannot open a phone's Bluetooth link; the driver connects it once.
                mode == HomeMode.CONNECTING && androidWaiting(ui) && !sessionPhoneConnected(ui) ->
                    Said(state, line, stringResource(R.string.carlink_home_say_connect_bluetooth),
                        CardAction(stringResource(R.string.carlink_home_open_bluetooth), actions::openBluetoothSettings), cancel, link.step)
                else -> Said(state, line, if (mode == HomeMode.NOT_ANSWERING) notAnswering(link) else null,
                    corner = Corner(cancel.icon, cancel.label, null), step = link.step)
            }
        }
        HomeMode.FAILED -> Said(CardState.FAILED,
            if (link.problem == LinkProblem.PHONE_DID_NOT_ANSWER) stateLine(CardState.MISSED) else stateLine(CardState.FAILED),
            failureMessage(ui), failureActionsFor(ui).firstNotNullOfOrNull { failureAction(it, ui, actions, local) }, help, link.step)
        else -> null
    }
}

/** What to do on a phone that has not answered for a while. */
@Composable
private fun notAnswering(link: LinkState): String =
    stringResource(if (link.transport == Transport.USB) R.string.carlink_home_say_not_answering_usb else R.string.carlink_home_say_not_answering)

/** A failure in a few words; the whole story is in the card's help. */
@Composable
private fun failureMessage(ui: HomeUi): String {
    val link = ui.home.link
    return when (link.problem) {
        // Their titles are what the card's line already says.
        LinkProblem.PHONE_DID_NOT_ANSWER -> notAnswering(link)
        LinkProblem.ENGINE, null -> stringResource(R.string.carlink_home_say_stopped, link.engine?.let { engineName(it) } ?: "CarLink")
        else -> failureCopy(link, ui.network, ui.wirelessUnavailable(Engine.ANDROID_AUTO)).first
    }
}

/** What stands in the way before anything can start: said on the phone used last, or on the Add card where there is none. */
@Composable
private fun blockedSaid(mode: HomeMode, ui: HomeUi, actions: HomeActions, local: HomeLocal): Said? = when (mode) {
    HomeMode.PERMISSION -> Said(CardState.BLOCKED, stringResource(R.string.carlink_home_needs_ok), stringResource(R.string.carlink_home_say_permission),
        CardAction(stringResource(R.string.carlink_home_permission_action), actions::requestPermissions))
    // Android's one-tap "turn on Bluetooth" dialog, not its settings page.
    HomeMode.BLUETOOTH_OFF -> Said(CardState.BLOCKED, stringResource(R.string.carlink_home_not_yet), stringResource(R.string.carlink_home_say_bluetooth_off),
        CardAction(stringResource(R.string.carlink_home_fix_turn_on)) { actions.fix(LinkProblem.BLUETOOTH_OFF) })
    // Always so on this stereo: said quietly.
    HomeMode.CABLE_ONLY -> Said(CardState.IDLE, stringResource(R.string.carlink_home_cable_phone), stringResource(R.string.carlink_home_say_cable),
        CardAction(stringResource(R.string.carlink_home_how_to_connect_short), local.cableHelp))
    else -> null
}

/** The phones' cards, by name only: a card must not move because its phone's Bluetooth comes or goes. */
@Composable
private fun choices(mode: HomeMode, ui: HomeUi, actions: HomeActions, local: HomeLocal): List<Choice> {
    val link = ui.home.link
    val session = sessionSaid(mode, ui, actions, local)
    // While a phone is added, its own card says what is missing.
    val blocked = if (ui.adding == null) blockedSaid(mode, ui, actions, local) else null
    val switch = ui.pendingSwitch
    // Android Auto on this screen has no phone; its session belongs to its own card.
    val onScreen = ui.connection.offersAndroidAutoOnScreen
    val self = onScreen && session != null && link.engine == Engine.ANDROID_AUTO && link.phoneName == null && link.phoneAddress == null
    val sessionsPhone = if (session == null || self) null else ui.home.phones.firstOrNull { sessionPhone(link, it) }
        // A start that was refused before it had a phone.
        ?: ui.home.defaultPhone.takeIf { mode == HomeMode.FAILED && link.phoneName == null && link.phoneAddress == null }
    val list = mutableListOf<Choice>()
    fun Said.tap(other: () -> Unit): () -> Unit = action?.onClick ?: if (state.connecting) actions::disconnect else other

    ui.home.phones.forEach { phone ->
        val runs = if (phone.cableOnly) stringResource(R.string.carlink_home_cable_phone) else phoneRuns(phone)
        val option = ui.pendingChoice?.firstOrNull { it.address.equals(phone.address, ignoreCase = true) }
        val said = when {
            switch != null && isPhone(switch, phone) -> switchSaid(switch, ui, actions)
            phone == sessionsPhone -> session
            session != null && phone.address.uppercase() in ui.home.missed -> Said(CardState.MISSED, stateLine(CardState.MISSED))
            option != null -> Said(CardState.ASKS, runs, action = CardAction(stringResource(R.string.carlink_home_connect)) { actions.choosePhone(option) },
                corner = Corner(R.drawable.carlink_ic_close, R.string.carlink_choose_phone_later, actions::dismissChoice))
            phone == ui.home.defaultPhone -> blocked
            else -> null
        } ?: Said(CardState.IDLE, runs)
        list += Choice(isolate(phone.name), said, phone.kind, onHold = actions::openPhones, onClick = said.tap {
            when {
                // A phone of unknown kind asks first (the Phones sheet's chooser).
                phone.kind == PhoneKind.UNKNOWN -> actions.openPhones()
                session != null && mode != HomeMode.FAILED -> if (phone == sessionsPhone) actions.returnToProjection() else actions.switchTo(phone)
                else -> actions.connect(phone)
            }
        })
    }
    // A cable session's phone may not be a paired one, nor the one that asks to take over: they still get their card.
    if (session != null && !self && sessionsPhone == null) {
        val name = link.phoneName?.let(::isolate) ?: link.engine?.let { engineName(it) }.orEmpty()
        list += Choice(name, session, if (link.engine == Engine.CARPLAY) PhoneKind.IPHONE else PhoneKind.ANDROID,
            onClick = session.tap(actions::returnToProjection))
    }
    if (switch != null && ui.home.phones.none { isPhone(switch, it) }) {
        val said = switchSaid(switch, ui, actions)
        list += Choice(switch.phoneName?.let(::isolate) ?: engineName(switch.engine), said,
            if (switch.engine == Engine.CARPLAY) PhoneKind.IPHONE else PhoneKind.ANDROID, onClick = said.tap {})
    }
    list.sortBy { it.name.lowercase() }
    // A module stereo cannot list the phones paired with its module: a new one connects through it.
    if (ui.bluetoothViaModule) {
        list += Choice(stringResource(R.string.carlink_home_new_iphone), Said(CardState.IDLE, null), PhoneKind.IPHONE) { actions.connectNew(PhoneKind.IPHONE) }
        list += Choice(stringResource(R.string.carlink_home_new_android), Said(CardState.IDLE, null), PhoneKind.ANDROID) { actions.connectNew(PhoneKind.ANDROID) }
    }
    if (onScreen) {
        val said = session.takeIf { self } ?: Said(CardState.IDLE, null)
        list += Choice(stringResource(R.string.carlink_home_aa_on_screen), said, PhoneKind.ANDROID,
            onClick = said.tap(if (self) actions::returnToProjection else actions::startSelf))
    }
    return list
}

/** [phone] is the one [request] is for. */
private fun isPhone(request: SessionRequest, phone: PairedPhone): Boolean =
    request.phoneAddress?.equals(phone.address, ignoreCase = true) ?: (request.phoneName != null && phone.name == request.phoneName)

/** Another phone was plugged in while one runs: switch to it? */
@Composable
private fun switchSaid(request: SessionRequest, ui: HomeUi, actions: HomeActions): Said {
    val link = ui.home.link
    val engine = link.engine?.let { engineName(it) }.orEmpty()
    return Said(CardState.ASKS,
        stringResource(if (request.transport == Transport.USB) R.string.carlink_switch_via_usb else R.string.carlink_switch_via_wireless),
        link.phoneName?.let { stringResource(R.string.carlink_home_say_switch, engine, isolate(it)) } ?: stringResource(R.string.carlink_switch_body, engine),
        CardAction(stringResource(R.string.carlink_switch_confirm), actions::acceptSwitch),
        Corner(R.drawable.carlink_ic_close, R.string.carlink_switch_keep, actions::declineSwitch))
}

/** The Add card. With no phone known it is the only one, and says what stands in the way. */
@Composable
private fun addChoice(mode: HomeMode, ui: HomeUi, actions: HomeActions, local: HomeLocal): Choice {
    ui.adding?.let { return addingChoice(it, ui, actions, local) }
    val add = if (ui.bluetoothViaModule) actions::openPhones else actions::pairPhone
    val said = blockedSaid(mode, ui, actions, local).takeIf { ui.home.defaultPhone == null } ?: Said(CardState.IDLE, null,
        stringResource(R.string.carlink_home_ready_body).takeIf { ui.home.phones.isEmpty() })
    return Choice(stringResource(R.string.carlink_home_add_phone), said, null, onClick = said.action?.onClick ?: add)
}

/** The Add card while it waits for a phone: this screen's Bluetooth name is what the driver looks for on it. */
@Composable
private fun addingChoice(adding: AddingPhone, ui: HomeUi, actions: HomeActions, local: HomeLocal): Choice {
    val pairing = adding.pairing
    val add = stringResource(R.string.carlink_home_add_phone)
    val stop = Corner(R.drawable.carlink_ic_close, R.string.carlink_home_cancel, actions::stopAdding)
    fun Said.with(corner: Corner) = Said(state, line, message, action, corner)
    val missing = when {
        ui.permissionsNeeded -> blockedSaid(HomeMode.PERMISSION, ui, actions, local)
        ui.cableOnly -> Said(CardState.ASKS, null, stringResource(R.string.carlink_home_say_cable),
            CardAction(stringResource(R.string.carlink_home_how_to_connect_short), local.cableHelp))
        pairing is PairingSession.State.BluetoothOff -> blockedSaid(HomeMode.BLUETOOTH_OFF, ui, actions, local)
        else -> null
    }
    if (missing != null) return Choice(add, missing.with(stop), null, onClick = missing.action?.onClick ?: actions::stopAdding)
    // A tap on the card gives up, so its cross is only a picture.
    val quit = Corner(stop.icon, stop.label, null)
    val (name, said) = when (pairing) {
        is PairingSession.State.Pairing -> (pairing.phoneName?.let(::isolate) ?: add) to
            Said(CardState.ASKS, null, stringResource(R.string.carlink_home_say_pairing), corner = quit)
        is PairingSession.State.Paired -> (pairing.phoneName?.let(::isolate) ?: add) to
            Said(CardState.ASKS, null, stringResource(R.string.carlink_home_say_kind), corner = stop, answers = listOf(
                CardAction(stringResource(R.string.carlink_home_added_iphone)) { actions.chooseAddedKind(PhoneKind.IPHONE) },
                CardAction(stringResource(R.string.carlink_home_added_android)) { actions.chooseAddedKind(PhoneKind.ANDROID) }))
        else -> {
            // A non-breaking hyphen keeps the name whole on one line.
            val screen = (pairing as? PairingSession.State.Waiting)?.carName?.replace('-', '‑')
            (screen?.let(::isolate) ?: add) to when {
                !adding.visible -> Said(CardState.ASKS, null, stringResource(R.string.carlink_home_say_not_visible),
                    CardAction(stringResource(R.string.carlink_home_make_visible), actions::makeVisible), stop)
                else -> Said(CardState.ASKS, null, stringResource(when {
                    adding.late -> R.string.carlink_home_say_add_late
                    screen == null -> R.string.carlink_home_say_add_unnamed
                    else -> R.string.carlink_home_say_add
                }), corner = quit)
            }
        }
    }
    return Choice(name, said, null, onClick = said.action?.onClick ?: if (said.answers.isEmpty()) actions::stopAdding else ({}))
}

// --- Where it shows ----------------------------------------------------------------------------

/** The title over the cards. */
@Composable
private fun stageTitle(mode: HomeMode, ui: HomeUi, empty: Boolean): String = stringResource(when {
    ui.asksToSwitch -> R.string.carlink_home_title_switch
        ui.adding != null -> R.string.carlink_home_title_add
    mode == HomeMode.CONNECTING || mode == HomeMode.NOT_ANSWERING -> R.string.carlink_home_eyebrow_connecting
    mode == HomeMode.FAILED -> R.string.carlink_home_error_engine_title
    empty -> R.string.carlink_home_title_add
    else -> R.string.carlink_home_which_phone
})

/** For tests: the title, and each card in order. */
internal const val TAG_TITLE = "home-title"
internal const val TAG_CARD = "home-card-"

/** The title and the cards. Their places depend on the window and the number of phones, never on what is happening. */
@Composable
private fun Stage(mode: HomeMode, ui: HomeUi, phones: List<Choice>, add: Choice, primary: FocusRequester) {
    val s = flowSizes
    val all = phones + add
    val busy = all.any { it.state.dimsOthers }
    // Wheel and D-pad start on the card that asks for something, else the session's, else the phone used last.
    val first = listOf<(Choice) -> Boolean>({ it.state == CardState.ASKS }, { it.state.active },
        { it.name == ui.home.defaultPhone?.let { phone -> isolate(phone.name) } }).firstNotNullOfOrNull { test ->
        all.indexOfFirst(test).takeIf { it >= 0 } } ?: 0
    fun Modifier.card(i: Int) = testTag(TAG_CARD + i).then(if (i == first) Modifier.focusRequester(primary) else Modifier)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cards = cardLayout(maxWidth, maxHeight, s, CarLinkTokens.profile == UiProfile.CAR, phones.size, LocalDensity.current.fontScale)
        val title = @Composable {
            Text(stageTitle(mode, ui, phones.isEmpty()), style = flowTitle(if (cards != null) s.title else s.title * ROWS_TITLE), color = flowColors.fg,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                // Clear of the two corner buttons beside it.
                modifier = Modifier.padding(end = s.button * 1.6f).testTag(TAG_TITLE).semantics { heading(); liveRegion = LiveRegionMode.Polite })
        }
        if (cards != null) {
            // Room inside the scrolling row for the focus ring around its cards.
            val ring = s.focusGap + 8.dp
            val scroll = rememberScrollState()
            // Only as far as needed: a connecting phone that already shows does not move the shelf.
            val seen = with(LocalDensity.current) { cards.scrollFor(first, maxWidth).let { it.start.roundToPx()..it.endInclusive.roundToPx() } }
            val active = all[first].state.active
            if (!cards.fits) LaunchedEffect(first, active) { if (active) scroll.animateScrollTo(scroll.value.coerceIn(seen)) }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(cards.gap, Alignment.CenterVertically)) {
                Box(Modifier.padding(horizontal = cards.start)) { title() }
                // A scrolling shelf runs to the edges of the window, so the phones past them show that there are more.
                Row(Modifier.focusGroup().then(if (cards.fits) Modifier else Modifier.horizontalScroll(scroll))
                    .padding(horizontal = cards.start, vertical = ring),
                    horizontalArrangement = Arrangement.spacedBy(cards.gap)) {
                    all.forEachIndexed { i, choice ->
                        val dimmed = busy && !choice.state.active
                        if (choice.art != null) PhoneCard(choice, cards, Modifier.card(i), dimmed)
                        else AddCard(choice, cards, Modifier.card(i), dimmed, only = phones.isEmpty())
                    }
                }
            }
        } else {
            // Upright, split screen or very low: the same cards as rows.
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = s.margin / 2, vertical = s.gap * 1.6f),
                verticalArrangement = Arrangement.spacedBy(s.gap * 0.8f)) {
                title()
                Spacer(Modifier.height(s.gap * 0.4f))
                all.forEachIndexed { i, choice -> ChoiceRow(choice, Modifier.card(i), dimmed = busy && !choice.state.active) }
            }
        }
    }
}

/**
 * Where the cards go in a window.
 * [addWidth]: the Add card, last on the shelf; [pad]: beside a card's words; [artWidth], [artHeight]: its phone;
 * [messageLines]: always kept free for what a card may have to say, so nothing moves when it does.
 */
internal class CardLayout(val width: Dp, val height: Dp, val addWidth: Dp, val gap: Dp, val start: Dp, val fits: Boolean, val pad: Dp,
                          val artWidth: Dp, val artHeight: Dp, val messageLines: Int, private val count: Int) {
    /** The scroll positions at which card [index] shows in full in a window [maxWidth] wide. */
    fun scrollFor(index: Int, maxWidth: Dp): ClosedRange<Dp> {
        val left = (width + gap) * index
        return (left + start * 2 + (if (index == count) addWidth else width) - maxWidth).coerceIn(0.dp, left)..left
    }
}

/** The title over rows: a split screen has little room beside the two corner buttons. */
private const val ROWS_TITLE = 0.58f

/**
 * Null: too narrow or low for cards; the phones are rows. Up to [SHELF_PHONES] phones and the Add card share the width; with
 * more the row scrolls, and part of the next phone shows at the edge.
 */
internal fun cardLayout(maxWidth: Dp, maxHeight: Dp, s: FlowSizes, car: Boolean, count: Int, fontScale: Float = 1f): CardLayout? {
    val widest = if (car) 420.dp else if (maxWidth >= 1000.dp) 320.dp else 220.dp
    val narrowest = if (car) 176.dp else 136.dp
    val height = minOf(widest * 1.08f, maxHeight * 0.56f)
    val gap = s.gap * if (count >= SHELF_PHONES) 1f else 1.4f
    val room = maxWidth - s.margin * 2
    val fits = count <= SHELF_PHONES
    val shared = if (fits) (room - gap * count) / (count + ADD_SHARE)
        // Runs to the window's right edge.
        else (room + s.margin - gap * SHELF_PHONES) / (SHELF_PHONES + PEEK)
    val width = shared.coerceIn(narrowest, widest)
    val pad = minOf(s.gap * 1.5f, width * 0.08f)
    val label = s.label.value.dp * fontScale
    // About half its size per letter: a message of 50 letters needs a third line on a narrow card.
    val messageLines = if ((width - pad * 2) / (label * 0.52f) < 26f) 3 else 2
    val text = s.gap * 1.3f + s.heading.value.dp * fontScale * 1.3f + label * 1.3f * (1 + messageLines) + CARD_LINE_GAP * 2
    if (maxWidth <= maxHeight || height < text + s.row * 0.8f) return null
    val addWidth = if (count == 0) minOf(widest * 1.7f, room) else width * ADD_SHARE
    val content = (width + gap) * count + addWidth
    return CardLayout(width, height, addWidth, gap, if (fits) ((maxWidth - content) / 2).coerceAtLeast(s.gap) else s.margin, fits, pad,
        artWidth = minOf(width * 0.64f, widest * 0.5f), artHeight = (height - text - s.gap).coerceAtLeast(0.dp), messageLines, count)
}

/** More phones than this scroll. */
private const val SHELF_PHONES = 4
/** How much of the next phone shows. */
private const val PEEK = 0.4f
/** The Add card's width, as a share of a phone's. */
private const val ADD_SHARE = 0.7f
private val CARD_LINE_GAP = 4.dp

/** The other cards while one is busy. */
private const val DIMMED = 0.4f

/** A card: its fill, the outline that says it needs the driver, its tap, and its corner button on top. */
@Composable
private fun CardFrame(choice: Choice, size: Modifier, focus: Modifier, shape: Shape, dimmed: Boolean, fill: Color, edge: Color?,
                      cornerPad: Dp, content: @Composable BoxScope.() -> Unit) {
    val c = flowColors
    val card = remember { FocusRequester() }
    val corner = remember { FocusRequester() }
    val button = choice.said.corner?.takeIf { it.onClick != null }
    val outline = if (choice.state.active) stateColor(choice.state, c) else null
    Box(size) {
        Box(
            Modifier.fillMaxSize().then(focus).focusRequester(card)
                .then(if (button != null) Modifier.focusProperties { up = corner } else Modifier)
                .flowFocus(shape).clip(shape).background(if (choice.state.active) c.hi else fill)
                .then(if (outline != null) Modifier.border(2.dp, outline, shape) else if (edge != null) Modifier.border(1.5.dp, edge, shape) else Modifier)
                .combinedClickable(role = Role.Button,
                    onClickLabel = choice.said.action?.text ?: if (choice.state.connecting) stringResource(R.string.carlink_home_cancel) else null,
                    onLongClick = choice.onHold, onClick = choice.onClick)
                .semantics(mergeDescendants = true) {},
        ) { Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (dimmed) DIMMED else 1f }, content = content) }
        choice.said.corner?.let { mark ->
            val s = flowSizes
            Box(Modifier.align(Alignment.TopEnd).padding(cornerPad).size(s.icon * 1.9f)
                .then(if (button != null) Modifier.focusRequester(corner).focusProperties { down = card }.flowFocus(CircleShape).clip(CircleShape)
                    .background(c.line).clickable(role = Role.Button, onClick = button.onClick!!) else Modifier),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(mark.icon), if (button != null) stringResource(mark.label) else null, Modifier.size(s.icon),
                    tint = if (button != null) c.fg else c.dim)
            }
        }
    }
}

/** The button on a card. The whole card does the same, so it is no target of its own. */
@Composable
private fun Pill(text: String, modifier: Modifier = Modifier, fill: Color = Color.White, ink: Color = PILL_INK) {
    val s = flowSizes
    Text(text, modifier.background(fill, RoundedCornerShape(50)).border(1.dp, flowColors.line, RoundedCornerShape(50)).padding(horizontal = s.gap * 1.2f, vertical = s.gap * 0.55f),
        style = flowText(s.label, FontWeight.Medium, line = 1.15f), color = ink, textAlign = TextAlign.Center, maxLines = 2,
        overflow = TextOverflow.Ellipsis)
}

/** Each its own button. */
@Composable
private fun Answers(answers: List<CardAction>, stacked: Boolean) {
    val gap = Arrangement.spacedBy(flowSizes.gap * 0.6f)
    val pills = @Composable {
        answers.forEach { Pill(it.text, Modifier.flowFocus(CircleShape).clip(CircleShape).clickable(role = Role.Button, onClick = it.onClick),
            fill = flowColors.acc, ink = flowColors.onAcc) }
    }
    if (stacked) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = gap) { pills() } else Row(horizontalArrangement = gap) { pills() }
}

private val PILL_INK = Color(0xFF111114)

@Composable
private fun PhoneCard(choice: Choice, layout: CardLayout, focus: Modifier, dimmed: Boolean) {
    val c = flowColors
    val s = flowSizes
    val said = choice.said
    val connecting = choice.state.connecting
    CardFrame(choice, Modifier.size(layout.width, layout.height), focus, RoundedCornerShape(s.panelRadius * 1.4f), dimmed, c.panel,
        c.line.takeIf { !c.dark }, cornerPad = s.gap * 0.6f) {
        Box(Modifier.align(Alignment.BottomCenter).size(layout.artWidth, layout.artHeight), contentAlignment = Alignment.Center) {
            PhoneArt(choice.art ?: PhoneKind.UNKNOWN, Modifier.fillMaxSize(), cropped = true, mark = !connecting && said.action == null)
            if (connecting) FillingLogo(choice, Modifier.fillMaxSize().padding(bottom = if (said.action != null) layout.artHeight * 0.3f else 0.dp))
        }
        // Wider than the phone where its words need it.
        said.action?.let { Pill(it.text, Modifier.align(Alignment.BottomCenter).widthIn(max = layout.width - layout.pad * 2)
            .padding(bottom = if (connecting) layout.artHeight * 0.08f else layout.artHeight * 0.3f)) }
        Column(Modifier.padding(start = layout.pad, end = layout.pad, top = s.gap * 1.3f), verticalArrangement = Arrangement.spacedBy(CARD_LINE_GAP)) {
            Text(choice.name, style = flowText(s.heading, FontWeight.Medium), color = c.fg, maxLines = if (said.line == null) 2 else 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = if (said.corner != null) s.icon * 1.6f else 0.dp))
            if (said.line != null) Text(said.line, style = flowText(s.label), color = stateColor(choice.state, c), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (said.message != null) Text(said.message, style = flowText(s.label).copy(lineBreak = LineBreak.Paragraph), color = c.dim,
                maxLines = layout.messageLines, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Add phone; [only]: no phone is known, so it is the whole shelf. */
@Composable
private fun AddCard(choice: Choice, layout: CardLayout, focus: Modifier, dimmed: Boolean, only: Boolean) {
    val c = flowColors
    val s = flowSizes
    val said = choice.said
    CardFrame(choice, Modifier.size(layout.addWidth, layout.height), focus, RoundedCornerShape(s.panelRadius * 1.4f), dimmed, Color.Transparent,
        c.line, cornerPad = s.gap * 0.6f) {
        // From a fixed height down, so the plus and the name stay put when there is more to say.
        Column(Modifier.fillMaxSize().padding(horizontal = if (only) s.gap * 2f else 10.dp).padding(top = layout.height * if (only) 0.2f else 0.13f, bottom = s.gap),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(s.gap * 0.7f)) {
            val asks = said.state.active
            Icon(painterResource(if (said.state == CardState.ASKS) R.drawable.carlink_ic_bluetooth_searching else R.drawable.carlink_ic_add), null,
                Modifier.size(s.icon * 1.6f), tint = c.dim)
            Text(said.line ?: choice.name, style = flowText(if (only) s.heading else s.label, if (only || asks) FontWeight.Medium else FontWeight.Normal),
                maxLines = if (asks) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
                color = if (said.state.active) stateColor(said.state, c) else if (only) c.fg else c.dim, textAlign = TextAlign.Center)
            if (said.message != null) Text(said.message, style = flowText(s.label).copy(lineBreak = LineBreak.Paragraph), color = c.dim,
                textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            // No picture behind it: white would vanish on the light theme.
            said.action?.let { Pill(it.text, fill = c.acc, ink = c.onAcc) }
            if (said.answers.isNotEmpty()) Answers(said.answers, stacked = !only)
        }
    }
}

/** [PhoneCard] and [AddCard] as a row, where the window is upright or narrow. Its height is the same whatever it says. */
@Composable
private fun ChoiceRow(choice: Choice, focus: Modifier, dimmed: Boolean) {
    val c = flowColors
    val s = flowSizes
    val said = choice.said
    val scale = LocalDensity.current.fontScale
    // The name, two lines and the button's words.
    val height = s.gap * 1.6f + (s.body.value.dp * 1.3f + s.label.value.dp * 1.3f * 3) * scale + CARD_LINE_GAP * 2
    CardFrame(choice, Modifier.fillMaxWidth().height(height), focus, RoundedCornerShape(s.panelRadius), dimmed,
        if (choice.art == null) Color.Transparent else c.hi, c.line.takeIf { choice.art == null }, cornerPad = s.gap * 0.4f) {
        Row(Modifier.fillMaxSize().padding(horizontal = s.gap, vertical = s.gap * 0.8f), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(s.gap)) {
            Box(Modifier.width(s.row * 0.46f), contentAlignment = Alignment.Center) {
                val size = Modifier.size(s.row * 0.46f, height - s.gap * 1.6f)
                if (choice.art != null) PhoneArt(choice.art, size, mark = !choice.state.connecting)
                else Icon(painterResource(if (choice.state == CardState.ASKS) R.drawable.carlink_ic_bluetooth_searching else R.drawable.carlink_ic_add), null,
                    Modifier.size(s.icon * 1.2f), tint = c.dim)
                if (choice.state.connecting) FillingLogo(choice, size, share = 0.7f)
            }
            Column(Modifier.weight(1f).fillMaxHeight(),
                // The Add row says no more than its name, unless it is the only one.
                verticalArrangement = Arrangement.spacedBy(CARD_LINE_GAP, if (choice.art == null && said.message == null) Alignment.CenterVertically else Alignment.Top)) {
                Text(choice.name, style = flowText(s.body, FontWeight.Medium), color = c.fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = if (said.corner != null) s.icon * 1.6f else 0.dp))
                // The outline and the title say how it goes; the words are for what to do.
                (said.message ?: said.line)?.let {
                    Text(it, style = flowText(s.label).copy(lineBreak = LineBreak.Paragraph), overflow = TextOverflow.Ellipsis,
                        color = if (said.message != null) c.dim else stateColor(choice.state, c), maxLines = if (said.answers.isNotEmpty()) 1 else if (said.action == null) 3 else 2)
                }
                if (said.answers.isNotEmpty()) Answers(said.answers, stacked = false)
                said.action?.let { Text(it.text, style = flowText(s.label, FontWeight.Medium), color = c.accText, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

/** A phone in the floating button's list: its picture, name and one quiet line. No [onClick]: greyed out. [art] null: Add phone. */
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

/** [PhoneArt] on a plain canvas ([mark]: the faint logo on its screen). */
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
    val fill = remember(choice.name) { FillLevel(choice.said.step) }
    val frame = remember { mutableLongStateOf(0L) }
    // The frame clock: Android Auto's window carries on with the same wave.
    if (!LocalReduceMotion.current) LaunchedEffect(Unit) { while (true) withInfiniteAnimationFrameMillis { frame.longValue = it } }
    Canvas(modifier) {
        val now = frame.longValue
        val level = if (now == 0L) FillLevel.target(choice.said.step, 0, silent) else fill.at(now, choice.said.step, silent)
        drawIntoCanvas {
            drawFillingLogo(it.nativeCanvas, size.width, size.height, choice.art ?: PhoneKind.UNKNOWN, level, if (now == 0L) null else FillLevel.wave(now), share)
        }
    }
}

// --- What can be done about it -----------------------------------------------------------------

/**
 * The card's "?": the whole explanation and every way on, over Home, which keeps its place. For a failure, or while Home waits
 * for the phone's head unit server.
 */
@Composable
internal fun HelpSheet(ui: HomeUi, actions: HomeActions, local: HomeLocal, onDismiss: () -> Unit) = GlassSheet(onDismiss) {
    val link = ui.home.link
    val failed = link.stage == LinkStage.FAILED
    val (title, body) = if (failed) failureCopy(link, ui.network, ui.wirelessUnavailable(Engine.ANDROID_AUTO))
        else stringResource(R.string.carlink_home_say_server) to
            stringResource(R.string.carlink_home_server_waiting, isolate(link.phoneName ?: engineName(Engine.ANDROID_AUTO)))
    val ways = if (failed) failureActionsFor(ui).mapNotNull { failureAction(it, ui, actions, local) }
        else listOf(CardAction(stringResource(R.string.carlink_home_cancel), actions::disconnect))
    SheetHeader(title, body)
    Spacer(Modifier.height(flowSizes.gap))
    GlassGroup {
        ways.forEachIndexed { i, way ->
            if (i > 0) GroupDivider()
            LinkRow(way.text, { onDismiss(); way.onClick() })
        }
    }
}

/** Problems whose "Use Wi-Fi Direct" fix also connects again. */
private val WIFI_RETRY_PROBLEMS = setOf(LinkProblem.PHONE_REFUSED_WIFI, LinkProblem.PHONE_NEVER_REACHED_CAR,
    LinkProblem.PHONE_DID_NOT_JOIN, LinkProblem.CAR_WIFI_SETUP_FAILED)

@Composable
internal fun failureActionsFor(ui: HomeUi): List<FailureAction> =
    failureActions(ui.home.link.problem, ui.home.link.path ?: ui.network?.path, wifiDirectHere(),
        failedPhone(ui) != null && offersRepair(ui.home.link), otherWifiKnown = wifiMismatch(ui.network) != null,
        directBlocked = wifiDirectCrashesStereo())

/** What a failure action says and does. */
@Composable
private fun failureAction(action: FailureAction, ui: HomeUi, actions: HomeActions, local: HomeLocal): CardAction? {
    val problem = ui.home.link.problem
    val context = LocalContext.current
    return when (action) {
        FailureAction.ONE_TAP_FIX -> oneTapFix(problem)?.let { (label, _) -> CardAction(stringResource(label)) { problem?.let(actions::fix) } }
        FailureAction.USE_DIRECT -> CardAction(stringResource(R.string.carlink_home_fix_use_direct)) {
            // Refused / never reached: the fix also connects again.
            if (problem in WIFI_RETRY_PROBLEMS && problem != null) actions.fix(problem)
            else actions.setConnectionMethod(ConnectionMethod.WIFI_DIRECT)
        }
        FailureAction.TRY_DIRECT_AGAIN -> CardAction(stringResource(R.string.carlink_diag_p2p_try_again)) {
            com.carlink.core.connection.WifiDirectCrashGuard.tryAgain(context)
            actions.retry()
        }
        // Never given: ask for it right here; saving connects again.
        FailureAction.ENTER_WIFI -> CardAction(stringResource(R.string.carlink_home_same_wifi_enter), local.wifiPassword)
        FailureAction.PAIR -> CardAction(stringResource(R.string.carlink_home_pair_action), actions::pairPhone)
        FailureAction.BLUETOOTH_SETTINGS -> CardAction(stringResource(R.string.carlink_home_open_bluetooth_settings), actions::openBluetoothSettings)
        // Coming back from Android Auto's settings tries again by itself (rememberProblemFix).
        FailureAction.AA_SETTINGS -> CardAction(stringResource(R.string.carlink_home_open_aa_settings)) { problem?.let(actions::fix) }
        FailureAction.CABLE_HELP -> CardAction(stringResource(R.string.carlink_home_how_to_connect), local.cableHelp)
        // Home's Bluetooth chip sheet; the pick re-checks the blocked start (CarLinkViewModel.setUseAndroidBluetooth).
        FailureAction.SCREEN_BLUETOOTH -> CardAction(stringResource(R.string.carlink_home_use_screen_bt), actions::chooseBluetooth)
        FailureAction.REPAIR -> CardAction(stringResource(R.string.carlink_repair_action), local.repair)
        FailureAction.RETRY -> CardAction(stringResource(R.string.carlink_home_try_again), actions::retry)
        FailureAction.DIAGNOSTICS -> CardAction(stringResource(R.string.carlink_home_diagnostics)) { actions.navigate(Route.DIAGNOSTICS) }
        FailureAction.DISMISS -> CardAction(stringResource(R.string.carlink_home_close), actions::dismissFailure)
        // The dialog opens with this network's name filled in (HomeContent); the driver types its password.
        FailureAction.USE_CURRENT_WIFI -> wifiMismatch(ui.network)?.let { (joined, _) ->
            CardAction(stringResource(R.string.carlink_home_use_wifi_instead, isolate(joined)), local.wifiPassword) }
    }
}
