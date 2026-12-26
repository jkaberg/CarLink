package com.carlink.app.ui.diagnostics

import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.carlink.app.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.rememberLazyListState
import com.carlink.app.ui.flow.ButtonStyle
import com.carlink.app.ui.flow.FlowButton
import com.carlink.app.ui.flow.FlowSegmented
import com.carlink.app.ui.flow.flowColors
import com.carlink.app.ui.flow.flowFocus
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.flow.flowText
import com.carlink.app.ui.premium.GlassSheet
import com.carlink.app.ui.premium.SheetHeader
import com.carlink.app.ui.settings.MenuFrame
import com.carlink.app.ui.settings.MenuPage
import com.carlink.app.ui.settings.MenuPane
import com.carlink.app.ui.settings.SettingsGroup
import com.carlink.core.core.Engine
import com.carlink.core.core.LinkStage
import com.carlink.core.core.LinkState
import com.carlink.core.core.Transport
import com.carlink.app.diagnostics.CarPlayAuthSource
import com.carlink.app.diagnostics.CheckFix
import com.carlink.app.diagnostics.CheckId
import com.carlink.app.diagnostics.CheckInputs
import com.carlink.app.diagnostics.CheckResult
import com.carlink.app.diagnostics.CheckStatus
import com.carlink.app.diagnostics.Checks
import com.carlink.app.diagnostics.ConnectionLog
import com.carlink.app.diagnostics.DecoderInfo
import com.carlink.core.diagnostics.EventLog
import com.carlink.app.diagnostics.LogLine
import com.carlink.app.diagnostics.LogSource
import com.carlink.app.diagnostics.SystemScreens
import com.carlink.core.settings.SettingsCategory
import com.carlink.app.ui.CarLinkViewModel
import com.carlink.app.ui.components.StatGrid
import com.carlink.app.ui.components.engineName
import com.carlink.app.ui.components.formatElapsed
import com.carlink.app.ui.components.ltr
import com.carlink.app.ui.components.transportName
import com.carlink.app.ui.premium.GlassButton
import androidx.compose.ui.semantics.Role
import com.carlink.app.ui.settings.GroupDivider
import com.carlink.app.ui.settings.RowGlyph
import com.carlink.app.ui.settings.isCar
import com.carlink.app.ui.settings.rowPadding
import com.carlink.app.ui.theme.CarLinkTheme
import com.carlink.app.ui.theme.CarLinkTokens
import com.carlink.app.ui.theme.UiProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Everything Diagnostics renders, so previews and screenshots need no ViewModel. */
internal data class DiagnosticsUi(
    val link: LinkState,
    val connectedSince: Long?,
    val attemptStartedAt: Long?,
    /** Null while the checks run; their rows ([checkIds]) are there already. */
    val checks: List<CheckResult>?,
    /** Newest first; null while the engine logs are read. */
    val log: List<LogLine>?,
    /** Each known phone's connection record, most recently used first. */
    val health: List<com.carlink.core.connection.PhoneHealth> = emptyList(),
    /** This device and each known phone, with the facts detected and where each came from. */
    val detected: List<DetectedDevice> = emptyList(),
    /** Every check this stereo gets, in row order. */
    val checkIds: List<CheckId> = CheckId.entries.filter { id -> checks == null || checks.any { it.id == id } },
)

internal interface DiagnosticsActions {
    fun fix(fix: CheckFix) {}
    fun openSettings(category: SettingsCategory) {}
    fun shareLog() {}
    fun copyLog() {}
    /** "Report a problem on GitHub" ([rememberReportProblem]). */
    fun reportProblem() {}
}

/** The connection-log filter chips. */
internal enum class LogFilter(val source: LogSource?) { ALL(null), CARPLAY(LogSource.CARPLAY), ANDROID_AUTO(LogSource.ANDROID_AUTO), CARLINK(LogSource.CARLINK) }

/**
 * Diagnostics: "why isn't it working" in one place, as a page of the menu ([MenuFrame]). A summary,
 * readiness checks (re-run on every resume, e.g. back from a system settings page), the live session
 * and the connection log of both engines and CarLink itself; nothing opens an engine screen.
 *
 * Every row is there from the first frame, in one order; answers fill in. What can grow (the phones'
 * records and the detected facts) comes last, so nothing above it moves.
 */
@Composable
internal fun DiagnosticsPane(vm: CarLinkViewModel, modifier: Modifier, toMenu: (() -> Unit)?, openPage: (MenuPage) -> Unit) {
    val context = LocalContext.current
    val home by vm.home.collectAsStateWithLifecycle()
    val connection by vm.connection.collectAsStateWithLifecycle()
    val attemptStartedAt by vm.attemptStartedAt.collectAsStateWithLifecycle()
    val health by vm.health.collectAsStateWithLifecycle()

    var resumes by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumes++ }

    val inputs = CheckInputs(
        bluetooth = home.bluetooth,
        phones = home.phones,
        autoConnectPaused = connection.autoConnectPaused,
        autoConnectEnabled = connection.autoConnectUsb || connection.autoConnectBluetooth,
        wirelessOnExternalBluetooth = connection.wirelessOnExternalBluetooth,
    )
    val checks by produceState<List<CheckResult>?>(null, inputs, resumes) {
        value = withContext(Dispatchers.Default) { Checks.evaluate(context, inputs) }
    }
    val checkIds = remember { Checks.ids(context) }
    val log = rememberConnectionLog()

    // A permission is asked for once from here; after that (or when Android stops showing the
    // prompt) Fix opens CarLink's app page, where it can always be granted.
    val asked = remember { mutableSetOf<String>() }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        resumes++
        vm.refreshPhones()
    }
    val scope = rememberCoroutineScope()
    val reportProblem = rememberReportProblem(vm)
    val actions = remember(vm) {
        object : DiagnosticsActions {
            override fun fix(fix: CheckFix) = when (fix) {
                CheckFix.OpenBluetoothSettings -> vm.openBluetoothSettings()
                CheckFix.OpenAppSettings -> vm.openAppSettings()
                CheckFix.OpenOverlaySettings -> SystemScreens.openOverlaySettings(context)
                CheckFix.OpenBatterySettings -> SystemScreens.openBatterySettings(context)
                CheckFix.ResumeAutoConnect -> vm.resumeAutoConnect()
                CheckFix.TryWifiDirectAgain -> {
                    com.carlink.core.connection.WifiDirectCrashGuard.tryAgain(context)
                    resumes += 1 // the checks are read again: the row goes back to "supported"
                }
                CheckFix.OpenWifiSettings -> runCatching {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }.let { }
                CheckFix.OpenStorageSettings -> runCatching {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }.let { }
                CheckFix.OpenPrivacySettings -> runCatching {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_PRIVACY_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }.let { }
                CheckFix.OpenVpnSettings -> runCatching {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_VPN_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }.let { }
                is CheckFix.OpenAppDetails -> runCatching {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", fix.packageName, null)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }.let { }
                is CheckFix.RequestPermissions ->
                    if (fix.permissions.isEmpty() || fix.permissions.any { it in asked }) vm.openAppSettings()
                    else {
                        asked += fix.permissions
                        permissionLauncher.launch(fix.permissions.toTypedArray())
                    }
            }
            override fun openSettings(category: SettingsCategory) = openPage(MenuPage.of(category))
            override fun shareLog() {
                scope.launch { shareConnectionLog(context) }
            }
            override fun copyLog() {
                scope.launch { copyConnectionLog(context) }
            }
            override fun reportProblem() = reportProblem()
        }
    }
    val detected by produceState<List<DetectedDevice>>(emptyList(), health, home.phones, resumes) {
        value = withContext(Dispatchers.Default) { detectedDevices(context) }
    }
    DiagnosticsContent(DiagnosticsUi(home.link, home.connectedSince, attemptStartedAt, checks, log, health, detected, checkIds), actions, modifier, toMenu)
}

/**
 * The engine logs, re-read every two seconds while the screen is resumed (only when a file
 * changed), merged with CarLink's live [EventLog]. Newest first.
 */
@Composable
private fun rememberConnectionLog(): List<LogLine>? {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val events by EventLog.entries.collectAsStateWithLifecycle()
    var engines by remember { mutableStateOf<List<List<LogLine>>?>(null) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var stamp: Long? = null
            while (true) {
                val now = withContext(Dispatchers.IO) { ConnectionLog.stamp(context) }
                if (now != stamp) {
                    engines = withContext(Dispatchers.IO) { ConnectionLog.readEngines(context) }
                    stamp = now
                }
                delay(2000)
            }
        }
    }
    val loaded = engines ?: return null
    return remember(loaded, events) { ConnectionLog.merge(*(loaded + listOf(ConnectionLog.events(events))).toTypedArray()) }
}

@Composable
internal fun DiagnosticsContent(ui: DiagnosticsUi, actions: DiagnosticsActions, modifier: Modifier = Modifier, toMenu: (() -> Unit)? = null,
                                initialFilter: LogFilter = LogFilter.ALL, initialItem: Int = 0) {
    var filter by rememberSaveable { mutableStateOf(initialFilter) }
    var open by rememberSaveable { mutableStateOf<CheckId?>(null) }
    MenuPane(stringResource(R.string.carlink_diag_title), modifier, toMenu?.let { stringResource(R.string.carlink_settings_title) to it },
        rememberLazyListState(initialItem)) {
        item("summary") { Summary(ui.checks, actions::reportProblem) }
        item("checks") { ChecksGroup(ui, actions) { open = it } }
        item("session") { SessionGroup(ui) }
        item("call-test") { CallAudioTestCard(ui.link.stage != LinkStage.IDLE) }
        item("log") {
            LogPanel(ui.log, filter, { filter = it }, actions, Modifier.fillParentMaxHeight(0.72f))
        }
        item("phones") { PhonesHealthCard(ui.health) }
        item("detected") { DetectionCard(ui.detected) }
    }
    ui.checks?.firstOrNull { it.id == open }?.let { result -> CheckSheet(result, actions) { open = null } }
}

// ---- Summary ------------------------------------------------------------------------------

/** The headline: are we ready? One glyph, one sentence, and "Report on GitHub" always in sight. */
@Composable
private fun Summary(checks: List<CheckResult>?, onReport: () -> Unit) {
    val c = flowColors
    val s = flowSizes
    val problems = checks?.let(Checks::problemCount)
    val failed = checks?.any { it.status == CheckStatus.FAIL } == true
    val (icon, tint) = when {
        problems == null -> R.drawable.carlink_ic_sync to c.dim
        problems == 0 -> R.drawable.carlink_ic_check_circle_filled to c.ok
        failed -> R.drawable.carlink_ic_error_filled to c.err
        else -> R.drawable.carlink_ic_warning_filled to c.warn
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = rowPadding).padding(bottom = s.gap * 2), verticalArrangement = Arrangement.spacedBy(s.gap)) {
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(s.icon * 1.4f), tint = tint)
            Spacer(Modifier.width(s.gap))
            Column(Modifier.weight(1f)) {
                Text(
                    when (problems) {
                        null -> stringResource(R.string.carlink_diag_checking)
                        0 -> stringResource(R.string.carlink_diag_checks_all_passed)
                        else -> pluralStringResource(R.plurals.carlink_diag_checks_problems, problems, problems)
                    },
                    style = flowText(s.body), color = c.fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(stringResource(R.string.carlink_diag_summary_body), style = flowText(s.label), color = c.dim)
            }
        }
        GlassButton(stringResource(R.string.carlink_report_action), onReport)
    }
}

// ---- Live session -------------------------------------------------------------------------

/** The session's facts: the same six tiles and the same detail line whether or not a phone is there. */
@Composable
private fun SessionGroup(ui: DiagnosticsUi) {
    val link = ui.link
    val c = flowColors
    val none = stringResource(R.string.carlink_diag_none)
    val idle = link.stage == LinkStage.IDLE
    val connecting = link.stage == LinkStage.WAITING || link.stage == LinkStage.CONNECTING
    // Time on the clock: connected time once live, the attempt's time while it runs, none after a failure.
    val elapsed = rememberElapsed(when {
        link.stage == LinkStage.CONNECTED -> ui.connectedSince
        connecting -> ui.attemptStartedAt
        else -> null
    })
    val tiles = listOf(
        R.string.carlink_diag_tile_status to stageName(link.stage),
        R.string.carlink_diag_phone_unnamed to (link.phoneName?.takeUnless { idle } ?: none),
        R.string.carlink_diag_tile_engine to (link.engine?.takeUnless { idle }?.let { engineName(it) } ?: none),
        R.string.carlink_diag_tile_transport to (link.transport?.takeUnless { idle }?.let { transportName(it) } ?: none),
        R.string.carlink_diag_tile_step to (if (connecting && link.stepCount > 0)
            stringResource(R.string.carlink_diag_step_value, link.step.coerceIn(1, link.stepCount), link.stepCount) else none),
        R.string.carlink_diag_tile_time to (elapsed?.let { formatElapsed(it) } ?: none),
    )
    // The driver's wording of why it waits; a failure's own detail; never the internal "phone_not_answering" marker.
    val detail = com.carlink.app.ui.home.noticeText(link)
        ?: link.detail?.takeIf { it.isNotBlank() && it != com.carlink.core.connection.DETAIL_PHONE_NOT_ANSWERING }
    val failed = link.stage == LinkStage.FAILED
    SettingsGroup(stringResource(R.string.carlink_diag_live_session)) {
        Column(Modifier.fillMaxWidth().padding(rowPadding), verticalArrangement = Arrangement.spacedBy(CarLinkTokens.dimens.targetGap)) {
            StatGrid(tiles.size, minTileWidth = if (isCar) 220.dp else 130.dp, maxColumns = 3) { i, m ->
                StatTile(stringResource(tiles[i].first), tiles[i].second, m)
            }
            StatTile(stringResource(if (failed) R.string.carlink_diag_tile_last_error else R.string.carlink_diag_tile_detail),
                detail ?: if (idle) stringResource(R.string.carlink_diag_idle_body) else none, Modifier.fillMaxWidth(),
                tint = if (failed) c.err else null, lines = if (isCar) 2 else 3)
        }
    }
}

/** A value on a quiet panel: its label above it. Always [lines] lines tall, however much there is to say. */
@Composable
internal fun StatTile(label: String, value: String, modifier: Modifier, tint: Color? = null, lines: Int = 1) {
    val c = flowColors
    val s = flowSizes
    Column(
        modifier.background(c.panel, RoundedCornerShape(s.radius)).padding(horizontal = if (isCar) 20.dp else 14.dp, vertical = if (isCar) 14.dp else 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = flowText(s.label), color = c.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = flowText(s.body).merge(TextStyle(fontFeatureSettings = "tnum")), color = tint ?: c.fg, minLines = lines, maxLines = lines,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun stageName(stage: LinkStage): String = stringResource(when (stage) {
    LinkStage.IDLE -> R.string.carlink_diag_stage_idle
    LinkStage.WAITING -> R.string.carlink_diag_stage_waiting
    LinkStage.CONNECTING -> R.string.carlink_diag_stage_connecting
    LinkStage.CONNECTED -> R.string.carlink_diag_stage_connected
    LinkStage.FAILED -> R.string.carlink_diag_stage_failed
})

/** Milliseconds since [since] (elapsedRealtime), updated once a second on the second; null without a start. */
@Composable
private fun rememberElapsed(since: Long?): Long? {
    val now by produceState(SystemClock.elapsedRealtime(), since) {
        if (since == null) return@produceState
        while (true) {
            value = SystemClock.elapsedRealtime()
            delay(1000 - (value - since).mod(1000L))
        }
    }
    return since?.let { (now - it).coerceAtLeast(0) }
}

// ---- Checks -------------------------------------------------------------------------------

@Composable
private fun ChecksGroup(ui: DiagnosticsUi, actions: DiagnosticsActions, onOpen: (CheckId) -> Unit) {
    SettingsGroup(stringResource(R.string.carlink_diag_checks)) {
        ui.checkIds.forEachIndexed { index, id ->
            if (index > 0) GroupDivider()
            CheckRow(id, ui.checks?.firstOrNull { it.id == id }, actions) { onOpen(id) }
        }
    }
}

/**
 * One readiness check: what it looks at, then the answer ("Checking…" until there is one), with a
 * glyph as well as a colour. One height for every answer; the rest of a long one opens in a sheet.
 */
@Composable
private fun CheckRow(id: CheckId, result: CheckResult?, actions: DiagnosticsActions, onOpen: () -> Unit) {
    val c = flowColors
    val s = flowSizes
    val name = checkName(id)
    val text = result?.let { checkText(it) }
    val fix = result?.let { checkFix(it, text?.fixLabel, actions) }
    val more = text?.supporting != null || text?.note != null || fix != null
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 560.dp
        Row(
            Modifier.fillMaxWidth().heightIn(min = s.row * 1.15f).flowFocus().clickable(enabled = more, role = Role.Button, onClick = onOpen)
                .padding(horizontal = rowPadding, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                StatusGlyph(result?.status)
                Spacer(Modifier.width(if (isCar) 18.dp else 12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, style = flowText(s.body), color = c.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(text?.title ?: stringResource(R.string.carlink_diag_checking), style = flowText(s.label), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = when (result?.status) {
                            CheckStatus.FAIL -> c.err
                            CheckStatus.WARN -> c.warn
                            else -> c.dim
                        })
                }
            }
            if (fix != null && wide) {
                val description = stringResource(R.string.carlink_diag_fix_a11y, name)
                Spacer(Modifier.width(s.gap))
                GlassButton(fix.first, fix.second, Modifier.semantics { contentDescription = description })
            }
            Spacer(Modifier.width(if (isCar) 16.dp else 12.dp))
            // Its place is kept on rows with nothing more to say.
            Icon(painterResource(R.drawable.carlink_ic_chevron_right), null, Modifier.size(s.icon * 0.93f), tint = if (more) c.faint else Color.Transparent)
        }
    }
}

/** What a check says in full, with its one way to put it right. */
@Composable
private fun CheckSheet(result: CheckResult, actions: DiagnosticsActions, onDismiss: () -> Unit) {
    val s = flowSizes
    val text = checkText(result)
    val fix = checkFix(result, text.fixLabel, actions)
    GlassSheet(onDismiss) {
        SheetHeader(text.title, text.supporting)
        if (text.note != null) {
            Spacer(Modifier.height(s.gap))
            Text(text.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (fix != null) {
            Spacer(Modifier.height(s.gap * 1.5f))
            FlowButton(fix.first, ButtonStyle.SOLID, { onDismiss(); fix.second() }, compact = true)
        }
    }
}

/** A check's action and its label. Automatic connection that is simply off is turned on in Settings, not by a system screen. */
@Composable
private fun checkFix(result: CheckResult, label: String?, actions: DiagnosticsActions): Pair<String, () -> Unit>? {
    val fix = result.fix
    return when {
        fix != null && label != null -> label to { actions.fix(fix) }
        result.id == CheckId.AUTO_CONNECT && result.status == CheckStatus.INFO ->
            stringResource(R.string.carlink_diag_open_settings) to { actions.openSettings(SettingsCategory.CONNECTION) }
        else -> null
    }
}

@Composable
private fun StatusGlyph(status: CheckStatus?) {
    val c = flowColors
    val (icon, tint, label) = when (status) {
        CheckStatus.PASS -> Triple(R.drawable.carlink_ic_check_circle_filled, c.ok, R.string.carlink_diag_status_pass)
        CheckStatus.WARN -> Triple(R.drawable.carlink_ic_warning_filled, c.warn, R.string.carlink_diag_status_warn)
        CheckStatus.FAIL -> Triple(R.drawable.carlink_ic_error_filled, c.err, R.string.carlink_diag_status_fail)
        CheckStatus.INFO -> Triple(R.drawable.carlink_ic_info, c.dim, R.string.carlink_diag_status_info)
        null -> Triple(R.drawable.carlink_ic_sync, c.faint, null)
    }
    Icon(painterResource(icon), label?.let { stringResource(it) }, Modifier.size(flowSizes.icon), tint = tint)
}

// ---- Connection log -----------------------------------------------------------------------

/** The log in a panel of its own height: it scrolls inside it, so new lines never move the page. */
@Composable
private fun LogPanel(log: List<LogLine>?, filter: LogFilter, onFilter: (LogFilter) -> Unit, actions: DiagnosticsActions, lines: Modifier) {
    val c = flowColors
    val s = flowSizes
    val shown = remember(log, filter) { log?.let { lines -> filter.source?.let { s -> lines.filter { it.source == s } } ?: lines } }
    Column(Modifier.padding(bottom = s.gap * 2)) {
        SettingsGroup(stringResource(R.string.carlink_diag_log_title)) {
            Column(Modifier.padding(horizontal = rowPadding), verticalArrangement = Arrangement.spacedBy(s.gap)) {
                Text(stringResource(R.string.carlink_diag_log_body), style = flowText(s.label), color = c.dim)
                // Share log, Copy full log and Report on GitHub (drivers look for the report QR here, #103); they wrap on a narrow pane.
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(CarLinkTokens.dimens.targetGap),
                    verticalArrangement = Arrangement.spacedBy(CarLinkTokens.dimens.targetGap)) {
                    GlassButton(stringResource(R.string.carlink_diag_log_share), actions::shareLog)
                    GlassButton(stringResource(R.string.carlink_diag_log_copy), actions::copyLog)
                    GlassButton(stringResource(R.string.carlink_report_action), actions::reportProblem)
                }
                FlowSegmented(LogFilter.entries.map { it to filterName(it) }, filter, onFilter)
            }
        }
        Box(lines.fillMaxWidth().padding(horizontal = rowPadding).background(c.panel, RoundedCornerShape(s.radius))) {
            when {
                shown == null -> LogMessage(R.drawable.carlink_ic_sync, stringResource(R.string.carlink_diag_log_loading), null)
                shown.isEmpty() -> LogMessage(R.drawable.carlink_ic_terminal,
                    if (filter == LogFilter.ALL) stringResource(R.string.carlink_diag_log_empty_title)
                    else stringResource(R.string.carlink_diag_log_empty_filtered, filterName(filter)),
                    stringResource(R.string.carlink_diag_log_empty_body))
                else -> LogLines(shown)
            }
        }
    }
}

@Composable
private fun filterName(filter: LogFilter): String = when (filter) {
    LogFilter.ALL -> stringResource(R.string.carlink_diag_log_filter_all)
    LogFilter.CARPLAY -> engineName(Engine.CARPLAY)
    LogFilter.ANDROID_AUTO -> engineName(Engine.ANDROID_AUTO)
    LogFilter.CARLINK -> stringResource(R.string.app_name)
}

@Composable
private fun LogMessage(icon: Int, title: String, body: String?) {
    Column(Modifier.fillMaxSize().padding(rowPadding), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        RowGlyph(icon, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (body != null) {
            Spacer(Modifier.height(4.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(max = 560.dp))
        }
    }
}

@Composable
private fun LogLines(lines: List<LogLine>) {
    val clock = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val mono = MaterialTheme.typography.bodySmall.merge(TextStyle(fontFamily = FontFamily.Monospace, letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = rowPadding, vertical = if (isCar) 12.dp else 8.dp)) {
        items(lines) { line -> LogRow(line, clock.format(Date(line.timeMillis)), mono) }
    }
}

@Composable
private fun LogRow(line: LogLine, time: String, mono: TextStyle) {
    val scheme = MaterialTheme.colorScheme
    val colors = CarLinkTokens.colors
    val sourceColor = when (line.source) {
        LogSource.CARPLAY -> colors.engineCarPlay
        LogSource.ANDROID_AUTO -> colors.engineAndroidAuto
        LogSource.CARLINK -> scheme.secondary
    }
    val textColor = when (line.level) {
        'E', 'A' -> scheme.error
        'W' -> colors.warning
        else -> scheme.onSurface.copy(alpha = 0.9f)
    }
    Column(Modifier.fillMaxWidth().padding(vertical = if (isCar) 10.dp else 6.dp).semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(if (isCar) 10.dp else 7.dp).clip(CircleShape).background(sourceColor))
            Spacer(Modifier.width(if (isCar) 12.dp else 8.dp))
            Text(ltr(time), style = MaterialTheme.typography.labelMedium.merge(TextStyle(fontFeatureSettings = "tnum")),
                color = colors.onSurfaceTertiary, maxLines = 1)
            Spacer(Modifier.width(if (isCar) 14.dp else 10.dp))
            Text(sourceName(line.source), style = MaterialTheme.typography.labelMedium, color = sourceColor, maxLines = 1)
            if (line.isProblem) {
                Spacer(Modifier.width(10.dp))
                Icon(painterResource(if (line.level == 'W') R.drawable.carlink_ic_warning_filled else R.drawable.carlink_ic_error_filled),
                    null, Modifier.size(if (isCar) 22.dp else 14.dp), tint = textColor)
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(line.text, style = mono, color = textColor, maxLines = 6, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = if (isCar) 22.dp else 15.dp))
    }
}

@Composable
private fun sourceName(source: LogSource): String = when (source) {
    LogSource.CARPLAY -> engineName(Engine.CARPLAY)
    LogSource.ANDROID_AUTO -> engineName(Engine.ANDROID_AUTO)
    LogSource.CARLINK -> stringResource(R.string.app_name)
}

// ---- Previews -----------------------------------------------------------------------------

internal val previewChecks = listOf(
    CheckResult(CheckId.CARPLAY_AUTHENTICATION, CheckStatus.FAIL, authSource = CarPlayAuthSource.MISSING),
    CheckResult(CheckId.BATTERY_OPTIMIZATION, CheckStatus.WARN, CheckFix.OpenBatterySettings),
    CheckResult(CheckId.AUTO_CONNECT, CheckStatus.WARN, CheckFix.ResumeAutoConnect),
    CheckResult(CheckId.BLUETOOTH, CheckStatus.PASS),
    CheckResult(CheckId.PAIRED_PHONES, CheckStatus.PASS, count = 2, unknownCount = 1),
    CheckResult(CheckId.H264_DECODER, CheckStatus.PASS, decoder = DecoderInfo("c2.qti.avc.decoder", 4096, 2176)),
    CheckResult(CheckId.WIFI_DIRECT, CheckStatus.INFO),
)

/**
 * A stereo whose Bluetooth is an external module (the user's FYT unit): every other check passes.
 * [likely] false shows the doubtful case (the phone is bonded to Android's own adapter).
 */
internal fun previewStereoChecks(likely: Boolean = true): List<CheckResult> {
    val signals = listOf(com.carlink.core.detect.StereoBluetoothSignal.MODULE_SERIAL_PORT,
        com.carlink.core.detect.StereoBluetoothSignal.MODULE_SETTING)
    val report = com.carlink.core.detect.StereoBluetoothReport(
        classification = if (likely) com.carlink.core.detect.StereoBluetooth.EXTERNAL_UNKNOWN
            else com.carlink.core.detect.StereoBluetooth.LIKELY_FALSE_POSITIVE,
        signals = signals, diAutoEvidence = "/dev/rf_serial exists", properties = emptyMap(), nodes = emptyMap(),
        daemonPort = com.carlink.core.detect.PortState.CLOSED, packages = emptyList(),
        adapter = com.carlink.core.detect.AdapterFacts(present = true, enabled = true, addressReal = !likely),
        bondedCount = 1, knownPhones = emptyList(),
    )
    return listOf(
        CheckResult(CheckId.CARPLAY_AUTHENTICATION, CheckStatus.PASS, authSource = CarPlayAuthSource.BUNDLED),
        CheckResult(CheckId.BLUETOOTH, CheckStatus.PASS),
        Checks.stereoBluetooth(report, overridden = false),
        CheckResult(CheckId.PAIRED_PHONES, CheckStatus.PASS, count = 1),
        CheckResult(CheckId.AUTO_CONNECT, CheckStatus.PASS),
        CheckResult(CheckId.USB_HOST, CheckStatus.PASS),
        CheckResult(CheckId.H264_DECODER, CheckStatus.PASS, decoder = DecoderInfo("OMX.sprd.h264.decoder", 1920, 1088)),
        CheckResult(CheckId.WIFI_DIRECT, CheckStatus.PASS),
    )
}

internal val previewLink = LinkState(LinkStage.CONNECTING, Engine.CARPLAY, Transport.WIRELESS, "Sara’s iPhone", 3, 5,
    "Starting video")

internal fun previewLog(now: Long = System.currentTimeMillis()): List<LogLine> = listOf(
    LogLine(now - 1_000, LogSource.CARPLAY, null, "Video stream started 1920x1080 @ 60 fps"),
    LogLine(now - 2_400, LogSource.CARLINK, null, "SessionManager: CarPlay session is live"),
    LogLine(now - 4_100, LogSource.CARPLAY, 'W', "AirPlay timeout waiting for RTSP SETUP, retrying"),
    LogLine(now - 6_900, LogSource.CARPLAY, null, "Wi-Fi joined, phone at [ip]"),
    LogLine(now - 9_300, LogSource.CARLINK, null, "Bluetooth: Sara’s iPhone ([address]) connected, starting CarPlay"),
    LogLine(now - 61_000, LogSource.ANDROID_AUTO, 'E', "Handshake failed: SSL read returned -1"),
    LogLine(now - 64_000, LogSource.ANDROID_AUTO, 'I', "Starting wireless Android Auto on port 5288"),
    LogLine(now - 66_500, LogSource.CARLINK, null, "UsbWatcher: Pixel 8 attached, Android Auto"),
)

private object PreviewActions : DiagnosticsActions

@Preview(name = "Car landscape", widthDp = 1440, heightDp = 810)
@Composable
private fun DiagnosticsCarPreview() {
    CarLinkTheme(profile = UiProfile.CAR) {
        MenuFrame(MenuPage.DIAGNOSTICS, {}, {}, null, {}) { _, modifier, toMenu ->
            DiagnosticsContent(DiagnosticsUi(previewLink, null, SystemClock.elapsedRealtime() - 12_000, previewChecks, previewLog()), PreviewActions, modifier, toMenu)
        }
    }
}

@Preview(name = "Phone portrait", widthDp = 400, heightDp = 860)
@Composable
private fun DiagnosticsPhonePreview() {
    CarLinkTheme(profile = UiProfile.HANDHELD) {
        MenuFrame(MenuPage.DIAGNOSTICS, {}, {}, null, {}) { _, modifier, toMenu ->
            DiagnosticsContent(DiagnosticsUi(LinkState.Idle, null, null, previewChecks, emptyList()), PreviewActions, modifier, toMenu)
        }
    }
}

/** This device, then every phone CarLink holds facts about ([com.carlink.core.detect.KnownPhones.allFacts]). */
private fun detectedDevices(context: android.content.Context): List<DetectedDevice> {
    val host = com.carlink.core.detect.HostFacts.read(context)
    val phones = com.carlink.core.detect.KnownPhones(context).allFacts().map { (address, facts) ->
        DetectedDevice(facts.name?.value ?: facts.modelLabel() ?: address, facts.lines() + "Id: " + address)
    }
    return listOf(DetectedDevice("This device: ${host.kind.name.lowercase().replace('_', ' ')} (${host.confidence.name.lowercase()} confidence)",
        host.evidence)) + phones
}
