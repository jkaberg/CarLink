package com.carlink.app.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.carlink.app.R
import com.carlink.app.diagnostics.AppInfo
import com.carlink.app.ui.components.CarLinkMark
import com.carlink.app.ui.premium.GlassSheet
import com.carlink.app.ui.premium.SheetHeader
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.carlink.app.ui.components.QrPanel
import com.carlink.app.ui.components.ltr
import com.carlink.app.ui.settings.GroupDivider
import com.carlink.app.ui.settings.LinkRow
import com.carlink.app.ui.settings.RowGlyph
import com.carlink.app.ui.settings.SettingsRow
import com.carlink.app.ui.settings.isCar
import com.carlink.app.ui.settings.rowPadding
import com.carlink.app.ui.theme.CarLinkTheme
import com.carlink.app.ui.theme.CarLinkTokens
import com.carlink.app.ui.theme.UiProfile
import androidx.compose.foundation.lazy.rememberLazyListState
import com.carlink.app.ui.flow.flowColors
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.flow.flowText
import com.carlink.app.ui.settings.MenuFrame
import com.carlink.app.ui.settings.MenuPage
import com.carlink.app.ui.settings.MenuPane
import com.carlink.app.ui.settings.SettingsGroup
import com.carlink.app.ui.settings.SwitchRow
import com.carlink.app.update.UpdateState
import com.carlink.app.update.progress
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Which parked-reading sheet About shows. */
internal enum class AboutSheet { NONE, LICENSES, CREDITS }

/** About › Updates: the updater's state as the row shows it (previews and the gallery supply their own). */
internal data class AboutUpdatesUi(
    /** The signed release build; other builds never check (update/Updates.kt). */
    val supported: Boolean,
    val state: UpdateState,
    val autoCheck: Boolean,
    /** Wall-clock time of the last check, 0 for never. */
    val lastCheck: Long,
    /** "Now" for the "last checked" text; fixed in the gallery. */
    val now: Long = System.currentTimeMillis(),
    /** "Get test versions" (GitHub pre-releases). */
    val testVersions: Boolean = false,
)

internal interface AboutUpdateActions {
    fun checkNow() {}
    fun setAutoCheck(enabled: Boolean) {}
    fun setTestVersions(enabled: Boolean) {}
}

internal object NoUpdateActions : AboutUpdateActions

/** Facts About shows; gathered once so previews can supply their own. */
internal data class AboutFacts(
    val versionName: String,
    val versionCode: Int,
    val carPlayEngine: String,
    val androidAutoEngine: String,
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val screen: String,
)

/**
 * About, a page of the menu: identity, updates, versions, this device, licenses and credits, and the
 * source as QR codes (links are never typed in a car).
 */
@Composable
internal fun AboutPane(modifier: Modifier, toMenu: (() -> Unit)?, labUnlocked: Boolean, onUnlockLab: () -> Unit) {
    val context = LocalContext.current
    val facts = remember {
        val (w, h) = AppInfo.screenPixels(context)
        AboutFacts(
            versionName = AppInfo.versionName,
            versionCode = AppInfo.versionCode,
            carPlayEngine = AppInfo.carPlayEngineVersion,
            androidAutoEngine = AppInfo.androidAutoEngineVersion,
            manufacturer = AppInfo.manufacturer,
            model = AppInfo.model,
            androidRelease = AppInfo.androidRelease,
            screen = "$w×$h",
        )
    }
    val updater = remember { com.carlink.app.update.Updates.get(context) }
    val state by updater.state.collectAsStateWithLifecycle()
    val autoCheck by updater.autoCheck.collectAsStateWithLifecycle()
    val lastCheck by updater.lastCheck.collectAsStateWithLifecycle()
    val testVersions by updater.testVersions.collectAsStateWithLifecycle()
    val actions = remember(updater) {
        object : AboutUpdateActions {
            override fun checkNow() { if (updater.state.value.progress != null) updater.progressOpen.value = true else updater.checkNow() }
            override fun setAutoCheck(enabled: Boolean) = updater.setAutoCheck(enabled)
            override fun setTestVersions(enabled: Boolean) = updater.setTestVersions(enabled)
        }
    }
    // Leaving About clears its "You're up to date" / "Couldn't reach GitHub" answer.
    DisposableEffect(updater) {
        onDispose { if (updater.state.value is UpdateState.UpToDate || updater.state.value is UpdateState.CheckFailed) updater.dismiss() }
    }
    AboutContent(facts, modifier, toMenu,
        updates = AboutUpdatesUi(updater.supported, state, autoCheck, lastCheck, System.currentTimeMillis(), testVersions),
        updateActions = actions, labUnlocked = labUnlocked, onUnlockLab = onUnlockLab)
}

@Composable
internal fun AboutContent(
    facts: AboutFacts,
    modifier: Modifier = Modifier,
    toMenu: (() -> Unit)? = null,
    initialSheet: AboutSheet = AboutSheet.NONE,
    updates: AboutUpdatesUi = previewUpdates,
    updateActions: AboutUpdateActions = NoUpdateActions,
    labUnlocked: Boolean = true,
    onUnlockLab: () -> Unit = {},
    initialItem: Int = 0,
) {
    // Seven taps on the version unlock Lab (USER_GUIDE.md); it was a row in Settings › General.
    var versionTaps by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val version = VersionTaps(if (labUnlocked) 0 else versionTaps) {
        if (!labUnlocked && ++versionTaps >= com.carlink.app.ui.settings.LAB_TAPS) { versionTaps = 0; onUnlockLab() }
    }
    var sheet by rememberSaveable { mutableStateOf(initialSheet) }
    var licenseText by rememberSaveable { mutableStateOf<String?>(null) }
    val openLicenses = { sheet = AboutSheet.LICENSES }
    val openCredits = { sheet = AboutSheet.CREDITS }

    MenuPane(stringResource(R.string.carlink_about_title), modifier, toMenu?.let { stringResource(R.string.carlink_settings_title) to it },
        rememberLazyListState(initialItem)) {
        item("identity") { Identity(facts, version) }
        item("updates") { UpdatesCard(facts, updates, updateActions) }
        item("info") { InfoCards(facts, openLicenses, openCredits) }
        item("source") { SourceCard() }
        item("legal") { LegalCard() }
    }

    when (sheet) {
        AboutSheet.NONE -> Unit
        AboutSheet.CREDITS -> GlassSheet({ sheet = AboutSheet.NONE }) {
            SheetHeader(stringResource(R.string.carlink_about_credits))
            Spacer(Modifier.height(flowSizes.gap))
            CreditsContent()
        }
        // One sheet for the list and each text, so opening a text only changes what it holds.
        AboutSheet.LICENSES -> GlassSheet({ sheet = AboutSheet.NONE; licenseText = null }, fill = true) {
            val path = licenseText
            BackHandler(path != null) { licenseText = null }
            SheetHeader(path?.let { licenseTitle(it) } ?: stringResource(R.string.carlink_about_licenses),
                onBack = if (path != null) {{ licenseText = null }} else null)
            Spacer(Modifier.height(flowSizes.gap))
            if (path == null) Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                LicensesContent(onRead = { licenseText = it })
            } else LicenseText(path)
        }
    }
}

// ---- Identity and source ------------------------------------------------------------------

/** Taps counted on the version so far (0 once Lab is unlocked), and what one more tap does. */
private class VersionTaps(val taps: Int, val onTap: () -> Unit)

/** The mark, the name and what it does, then the version (seven taps on it unlock Lab). */
@Composable
private fun Identity(facts: AboutFacts, taps: VersionTaps) {
    val c = flowColors
    val s = flowSizes
    Column(Modifier.fillMaxWidth().padding(bottom = s.gap * 2)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = rowPadding, vertical = s.gap).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically) {
            CarLinkMark(Modifier.size(if (isCar) 96.dp else 56.dp))
            Spacer(Modifier.width(s.gap))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.app_name), style = flowText(s.heading), color = c.fg, modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.carlink_about_tagline), style = flowText(s.label), color = c.dim)
            }
        }
        val remaining = com.carlink.app.ui.settings.LAB_TAPS - taps.taps
        SettingsRow(stringResource(R.string.carlink_about_version), onClick = taps.onTap,
            value = if (taps.taps >= 2) androidx.compose.ui.res.pluralStringResource(R.plurals.carlink_settings_lab_taps, remaining, remaining)
                else ltr(stringResource(R.string.carlink_about_version_value, facts.versionName, facts.versionCode)))
    }
}

@Composable
private fun SourceCard() {
    val qrSize = if (CarLinkTokens.profile == UiProfile.CAR) 200.dp else 148.dp
    SettingsGroup(stringResource(R.string.carlink_about_source)) {
        Column(Modifier.fillMaxWidth().padding(start = rowPadding, end = rowPadding, top = 6.dp, bottom = rowPadding)) {
            Text(stringResource(R.string.carlink_about_source_body), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(if (isCar) 24.dp else 16.dp))
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                // Text under each code can be wider than the code at large font scales; allow for it.
                val sideBySide = maxWidth >= qrSize * 2 + 48.dp
                val panels = @Composable {
                    QrPanel(stringResource(R.string.carlink_about_qr_carplay), AppInfo.CARPLAY_ENGINE_SOURCE, qrSize)
                    QrPanel(stringResource(R.string.carlink_about_qr_aa), AppInfo.ANDROID_AUTO_ENGINE_SOURCE, qrSize)
                }
                if (sideBySide) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) { panels() }
                } else {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) { panels() }
                }
            }
        }
    }
}

// ---- Updates ------------------------------------------------------------------------------

/** "Check for updates" with the answer under it, and the automatic-check switch. */
@Composable
private fun UpdatesCard(facts: AboutFacts, updates: AboutUpdatesUi, actions: AboutUpdateActions) {
    val state = updates.state
    val version = ltr(facts.versionName)
    val lastChecked = when {
        updates.lastCheck <= 0L -> stringResource(R.string.carlink_about_updates_never, version)
        else -> stringResource(R.string.carlink_about_updates_last_checked, version, relativeTime(updates.lastCheck, updates.now))
    }
    val available = when (state) {
        is UpdateState.Available -> state.release
        is UpdateState.Downloading -> state.release
        is UpdateState.Verifying -> state.release
        is UpdateState.NeedsPermission -> state.release
        is UpdateState.Installing -> state.release
        is UpdateState.Failed -> state.release
        else -> null
    }
    val description = when {
        !updates.supported -> stringResource(R.string.carlink_about_updates_unsupported)
        state is UpdateState.Checking -> stringResource(R.string.carlink_about_updates_checking)
        // A tap opens its sheet, with Cancel.
        state.progress != null -> stringResource(R.string.carlink_about_updates_downloading, ((state.progress ?: 0f).coerceAtLeast(0f) * 100).toInt())
        state is UpdateState.CheckFailed -> stringResource(
            if (state.rateLimited) R.string.carlink_about_updates_rate_limited else R.string.carlink_about_updates_failed)
        state is UpdateState.UpToDate -> stringResource(R.string.carlink_about_updates_up_to_date)
        available != null -> stringResource(R.string.carlink_about_updates_available, ltr(available.version.toString()))
        else -> lastChecked
    }
    SettingsGroup(stringResource(R.string.carlink_about_updates)) {
        SettingsRow(
            stringResource(R.string.carlink_about_check_updates),
            description = description,
            descriptions = if (updates.supported) listOf(lastChecked, stringResource(R.string.carlink_about_updates_checking),
                stringResource(R.string.carlink_about_updates_downloading, 100), stringResource(R.string.carlink_about_updates_rate_limited),
                stringResource(R.string.carlink_about_updates_failed), stringResource(R.string.carlink_about_updates_up_to_date)) else emptyList(),
            icon = R.drawable.carlink_ic_refresh,
            // Never greyed while it checks: only its line and the spinner change.
            enabled = updates.supported,
            onClick = { if (state !is UpdateState.Checking) actions.checkNow() },
            role = androidx.compose.ui.semantics.Role.Button,
            // Its place is kept while there is nothing to wait for.
            trailing = {
                Box(Modifier.size(CarLinkTokens.dimens.iconTertiary + 4.dp)) {
                    if (state is UpdateState.Checking) CircularProgressIndicator(Modifier.fillMaxSize(), color = flowColors.acc, strokeWidth = 3.dp)
                }
            },
        )
        GroupDivider()
        SwitchRow(stringResource(R.string.carlink_about_auto_updates), updates.autoCheck && updates.supported, actions::setAutoCheck,
            description = stringResource(R.string.carlink_about_auto_updates_body), icon = R.drawable.carlink_ic_schedule,
            enabled = updates.supported)
        GroupDivider()
        SwitchRow(stringResource(R.string.carlink_about_test_versions), updates.testVersions && updates.supported, actions::setTestVersions,
            description = stringResource(R.string.carlink_about_test_versions_body), icon = R.drawable.carlink_ic_bug_report,
            enabled = updates.supported)
    }
}

/** "just now", "5 minutes ago", "2 hours ago", "3 days ago" (Android's wording). */
@Composable
private fun relativeTime(time: Long, now: Long): String =
    if (now - time in 0 until 60_000L) stringResource(R.string.carlink_about_updates_just_now)
    else android.text.format.DateUtils.getRelativeTimeSpanString(time, now, android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()

// ---- Information --------------------------------------------------------------------------

@Composable
private fun InfoCards(facts: AboutFacts, onLicenses: () -> Unit, onCredits: () -> Unit) {
    SettingsGroup(stringResource(R.string.carlink_about_engines)) {
        SettingsRow(stringResource(R.string.carlink_about_carplay_engine), icon = R.drawable.carlink_ic_phone_iphone,
            description = stringResource(R.string.carlink_about_carplay_engine_value, ltr(facts.carPlayEngine)))
        GroupDivider()
        SettingsRow(stringResource(R.string.carlink_about_aa_engine), icon = R.drawable.carlink_ic_android,
            description = stringResource(R.string.carlink_about_aa_engine_value, ltr(facts.androidAutoEngine)))
    }
    SettingsGroup(stringResource(R.string.carlink_about_device)) {
        SettingsRow(stringResource(R.string.carlink_about_device_name, ltr(facts.manufacturer), ltr(facts.model)),
            icon = R.drawable.carlink_ic_devices,
            description = stringResource(R.string.carlink_about_device_system, ltr(facts.androidRelease), ltr(facts.screen)))
    }
    SettingsGroup(stringResource(R.string.carlink_about_open_source)) {
        LinkRow(stringResource(R.string.carlink_about_licenses), onLicenses, stringResource(R.string.carlink_about_licenses_body),
            R.drawable.carlink_ic_gavel)
        GroupDivider()
        LinkRow(stringResource(R.string.carlink_about_credits), onCredits, stringResource(R.string.carlink_about_credits_body),
            R.drawable.carlink_ic_groups)
    }
}

@Composable
private fun LegalCard() {
    SettingsGroup(stringResource(R.string.carlink_about_legal)) {
        Column(Modifier.fillMaxWidth().padding(start = rowPadding, end = rowPadding, top = 8.dp, bottom = rowPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(R.string.carlink_about_trademarks, R.string.carlink_about_not_certified, R.string.carlink_about_byd).forEach {
                Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ---- Sheets -------------------------------------------------------------------------------

@Composable
private fun ColumnScope.LicensesContent(onRead: (String) -> Unit) {
    Text(stringResource(R.string.carlink_about_licenses_intro), style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.carlink_about_licenses_source), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(CarLinkTokens.dimens.gutter))
    SettingsGroup(stringResource(R.string.carlink_about_full_texts)) {
        LinkRow(stringResource(R.string.carlink_about_read_agpl), { onRead(AppInfo.AGPL_ASSET) }, icon = R.drawable.carlink_ic_description)
        GroupDivider()
        LinkRow(stringResource(R.string.carlink_about_read_gpl), { onRead(AppInfo.GPL_ASSET) }, icon = R.drawable.carlink_ic_description)
        GroupDivider()
        LinkRow(stringResource(R.string.carlink_about_read_bydmate), { onRead(AppInfo.BYDMATE_ASSET) }, icon = R.drawable.carlink_ic_description)
    }
    SettingsGroup(stringResource(R.string.carlink_about_components)) {
        SettingsRow(stringResource(R.string.carlink_about_lic_diplay_name), description = stringResource(R.string.carlink_about_lic_diplay))
        SettingsRow(stringResource(R.string.carlink_about_lic_diauto_name), description = stringResource(R.string.carlink_about_lic_diauto))
        SettingsRow(stringResource(R.string.carlink_about_lic_bydmate_name), description = stringResource(R.string.carlink_about_lic_bydmate))
        SettingsRow(stringResource(R.string.carlink_about_lic_ffmpeg_name), description = stringResource(R.string.carlink_about_lic_ffmpeg))
        SettingsRow(stringResource(R.string.carlink_about_lic_libusb_name), description = stringResource(R.string.carlink_about_lic_libusb))
        SettingsRow(stringResource(R.string.carlink_about_lic_speex_name), description = stringResource(R.string.carlink_about_lic_speex))
        SettingsRow(stringResource(R.string.carlink_about_lic_bc_name), description = stringResource(R.string.carlink_about_lic_bc))
        SettingsRow(stringResource(R.string.carlink_about_lic_protobuf_name), description = stringResource(R.string.carlink_about_lic_protobuf))
        SettingsRow(stringResource(R.string.carlink_about_lic_glide_name), description = stringResource(R.string.carlink_about_lic_glide))
        SettingsRow(stringResource(R.string.carlink_about_lic_slf4j_name), description = stringResource(R.string.carlink_about_lic_slf4j))
        SettingsRow(stringResource(R.string.carlink_about_lic_apache_name), description = stringResource(R.string.carlink_about_lic_apache))
    }
    Text(stringResource(R.string.carlink_about_lic_others), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ColumnScope.CreditsContent() {
    SettingsRow(stringResource(R.string.carlink_about_lic_diplay_name), description = stringResource(R.string.carlink_about_credit_diplay))
    SettingsRow(stringResource(R.string.carlink_about_lic_diauto_name), description = stringResource(R.string.carlink_about_credit_diauto))
    SettingsRow(stringResource(R.string.carlink_about_credit_openheadunit_name), description = stringResource(R.string.carlink_about_credit_openheadunit))
    SettingsRow(stringResource(R.string.carlink_about_credit_headunit_name), description = stringResource(R.string.carlink_about_credit_headunit))
    SettingsRow(stringResource(R.string.carlink_about_credit_bydmate_name), description = stringResource(R.string.carlink_about_credit_bydmate))
    SettingsRow(stringResource(R.string.carlink_about_credit_symbols_name), description = stringResource(R.string.carlink_about_credit_symbols))
}

@Composable
private fun licenseTitle(path: String): String = stringResource(when (path) {
    AppInfo.AGPL_ASSET -> R.string.carlink_about_read_agpl
    AppInfo.GPL_ASSET -> R.string.carlink_about_read_gpl
    else -> R.string.carlink_about_read_bydmate
})

/** A full license, reflowed into paragraphs and laid out lazily (the AGPL is ~650 lines). */
@Composable
private fun ColumnScope.LicenseText(path: String) {
    val context = LocalContext.current
    val paragraphs by produceState<List<String>?>(null, path) {
        value = withContext(Dispatchers.IO) { AppInfo.readAsset(context, path)?.let(AppInfo::paragraphs).orEmpty() }
    }
    val list = paragraphs ?: return
    if (list.isEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowGlyph(R.drawable.carlink_ic_info, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.carlink_about_text_unavailable), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
        items(list) { paragraph ->
            Text(paragraph, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 16.dp))
        }
    }
}

// ---- Previews -----------------------------------------------------------------------------

internal val previewFacts = AboutFacts("1.0.0", 10000, "0.2.15", "0.3.11", "BYD", "DiLink5", "10", "1920×1080")

/** A release build that checked two hours ago. */
internal val previewUpdates = AboutUpdatesUi(supported = true, state = UpdateState.Idle, autoCheck = true,
    lastCheck = 1_760_000_000_000L - 2 * 60 * 60 * 1000L, now = 1_760_000_000_000L)

@Preview(name = "Car landscape", widthDp = 1440, heightDp = 810)
@Composable
private fun AboutCarPreview() {
    CarLinkTheme(profile = UiProfile.CAR) { MenuFrame(MenuPage.ABOUT, {}, {}, null, {}) { _, modifier, toMenu -> AboutContent(previewFacts, modifier, toMenu) } }
}

@Preview(name = "Phone portrait", widthDp = 400, heightDp = 860)
@Composable
private fun AboutPhonePreview() {
    CarLinkTheme(profile = UiProfile.HANDHELD) { MenuFrame(MenuPage.ABOUT, {}, {}, null, {}) { _, modifier, toMenu -> AboutContent(previewFacts, modifier, toMenu) } }
}
