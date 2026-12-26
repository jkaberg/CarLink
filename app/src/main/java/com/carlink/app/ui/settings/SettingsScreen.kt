package com.carlink.app.ui.settings

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.carlink.app.R
import com.carlink.app.diagnostics.AppInfo
import com.carlink.app.diagnostics.CheckFix
import com.carlink.app.diagnostics.Checks
import com.carlink.app.ui.CarLinkViewModel
import com.carlink.app.ui.Route
import com.carlink.app.ui.about.AboutPane
import com.carlink.app.ui.diagnostics.DiagnosticsPane
import com.carlink.app.ui.flow.FlowMaterial
import com.carlink.app.ui.flow.FlowSegmented
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.theme.ThemeMode
import com.carlink.app.ui.theme.UiProfileMode
import com.carlink.core.core.Engine
import com.carlink.core.settings.AdvancedSetting
import com.carlink.core.settings.AdvancedSettings
import com.carlink.core.settings.Control
import com.carlink.core.settings.EngineAccess
import com.carlink.core.settings.InterfaceSize
import com.carlink.core.settings.Overrides
import com.carlink.core.settings.Picture
import com.carlink.core.settings.SettingsCategory
import com.carlink.core.settings.UnifiedSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * CarLink's Settings, entirely native: one set of Essentials for both engines, every engine
 * option under "Show advanced", and a hidden Lab. Diagnostics and About are pages of the same menu.
 * The engines' own settings screens are never opened.
 */
@Composable
fun SettingsScreen(vm: CarLinkViewModel, page: MenuPage?, onPage: (MenuPage?) -> Unit, onBack: () -> Unit, navigate: (Route) -> Unit) {
    val unified by vm.unified.collectAsStateWithLifecycle()
    val connection by vm.connection.collectAsStateWithLifecycle()
    val display by vm.display.collectAsStateWithLifecycle()
    val network by vm.network.collectAsStateWithLifecycle()
    val vehicle by vm.vehicle.collectAsStateWithLifecycle()
    val stereoBluetooth by vm.stereoBluetooth.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val access = remember { EngineAccess(context.applicationContext) }
    val engineValues = remember { mutableStateOf<Map<String, String>?>(null) }

    // Engine values are only needed while an Advanced view is open. Android Auto's come over IPC
    // from ":aa", so read everything on a background dispatcher. Re-read after a Picture or
    // Interface size change: the coordinator rewrites those engine values then.
    var wantsEngineValues by remember { mutableStateOf(false) }
    // Root mode is offered where an `su` binary exists (a file check: running su would prompt);
    // a vendor projection app that takes the phone first is named with the way to turn it off.
    var rootAvailable by remember { mutableStateOf(false) }
    var otherApps by remember { mutableStateOf<com.carlink.app.diagnostics.CheckResult?>(null) }
    // Re-read on every resume too: the driver turns the other app off in Android's app info.
    var resumes by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { resumes++; onPauseOrDispose { } }
    LaunchedEffect(resumes) {
        withContext(Dispatchers.IO) {
            rootAvailable = suBinaryPresent()
            otherApps = runCatching { Checks.competingApps(context.applicationContext) }.getOrNull()
        }
    }
    LaunchedEffect(wantsEngineValues, unified.picture, unified.interfaceSize) {
        if (!wantsEngineValues) return@LaunchedEffect
        if (engineValues.value != null) delay(ENGINE_REREAD_DELAY_MS)
        engineValues.value = withContext(Dispatchers.IO) { readEngineValues(access) }
    }

    // Re-read on every resume: the driver grants "Display over other apps" in Android's settings.
    var overlayAllowed by remember { mutableStateOf(true) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        overlayAllowed = Build.VERSION.SDK_INT < 23 || android.provider.Settings.canDrawOverlays(context)
        onPauseOrDispose { }
    }

    // Back up and Restore: the passwords question, the file pickers, then a confirm before writing.
    var askPasswords by remember { mutableStateOf(false) }
    var withPasswords by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<SettingsBackup.Backup?>(null) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    val toast = { res: Int -> android.widget.Toast.makeText(context, res, android.widget.Toast.LENGTH_SHORT).show() }
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val brand = vehicle.brand
        vm.viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val text = SettingsBackup.export(context, brand, readEngineValues(access), withPasswords)
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }.isSuccess
            }
            toast(if (saved) R.string.carlink_backup_done else R.string.carlink_backup_failed)
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        vm.viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { SettingsBackup.parse(readSmallText(context, uri)) } }
                .onSuccess { pendingRestore = it }
                .onFailure { restoreError = it.message }
        }
    }

    val finishCount by vm.finishCount.collectAsStateWithLifecycle()
    // Re-read when the session changes: the dimmer goes away with it.
    var dimmer by remember(link.stage) { mutableIntStateOf(com.carlink.app.switcher.ScreenDimmer.level) }
    val goTo = navigate
    val actions = remember(vm) {
        object : SettingsActions {
            override fun update(change: (UnifiedSettings) -> UnifiedSettings) = vm.updateSettings(change)
            override fun checkCarBattery(done: (com.shilapi.xcertplay.hud.BydAdbAccess.Status?) -> Unit) = vm.checkCarBattery(done)
            override fun setAutoConnectBluetooth(on: Boolean) = vm.setAutoConnectBluetooth(on)
            override fun setAutoConnectUsb(on: Boolean) = vm.setAutoConnectUsb(on)
            override fun setStartOnBoot(on: Boolean) = vm.setStartOnBoot(on)
            override fun setFloatingSwitcher(on: Boolean) = vm.setFloatingSwitcher(on)
            override fun setDimmer(level: Int) {
                com.carlink.app.switcher.ScreenDimmer.set(context, level)
                dimmer = com.carlink.app.switcher.ScreenDimmer.level
            }
            override fun setWirelessOnExternalBluetooth(on: Boolean) = vm.setWirelessOnExternalBluetooth(on)
            override fun setUseStereoBluetooth(on: Boolean) = vm.setUseStereoBluetooth(on)
            override fun setBluetoothChoice(choice: com.carlink.core.settings.BluetoothChoice) = vm.setBluetoothChoice(choice)
            override fun setRootMode(on: Boolean) = vm.setRootMode(on)
            override fun setAutoCarHotspot(on: Boolean) = vm.setAutoCarHotspot(on)
            override fun setPauseHomeWifi(on: Boolean) = vm.setPauseHomeWifi(on)
            override fun setAndroidAutoOnScreen(on: Boolean) = vm.setAndroidAutoOnScreen(on)
            override fun resetLearned() {
                com.carlink.core.learn.Learned.resetAll(context) // main thread: the connection history lives there
                toast(R.string.carlink_settings_reset_learned_done)
            }
            override fun openOverlayPermission() = vm.fix(com.carlink.core.core.LinkProblem.OVERLAY)
            override fun resumeAutoConnect() = vm.resumeAutoConnect()
            override fun setThemeMode(mode: ThemeMode) = vm.setThemeMode(mode)
            override fun setUiProfileMode(mode: UiProfileMode) = vm.setUiProfileMode(mode)
            override fun setInterfaceScale(scale: Float) = vm.setInterfaceScale(scale)
            override fun setRenderingMode(mode: com.carlink.app.ui.theme.RenderingMode) = vm.setRenderingMode(mode)
            override fun openBluetoothSettings() = vm.openBluetoothSettings()
            override fun openAppSettings() = vm.openAppSettings()
            override fun setCarBrand(brand: com.carlink.core.settings.CarBrand) = vm.setCarBrand(brand)
            override fun navigate(route: Route) = goTo(route)
            override fun returnToProjection() { vm.settingsFromCar.value = false; vm.returnToProjection() }
            override suspend fun readCarHotspot() = vm.readCarHotspot()
            override suspend fun readSavedWifiPassword(ssid: String) = vm.readSavedWifiPassword(ssid)
            override fun saveCarHotspot(details: com.carlink.core.settings.WifiDetails) = vm.saveCarHotspot(details)
            override fun forgetAndRepair(phone: com.carlink.core.detect.PairedPhone) = vm.forgetAndRepair(phone)
            override fun backupSettings() { askPasswords = true }
            override fun openOtherProjectionApp() {
                (otherApps?.fix as? CheckFix.OpenAppDetails)?.let { vm.openAppDetails(it.packageName) }
            }
            override fun openBackgroundStartList() = com.carlink.app.entry.BydBackgroundStart.open(context)
            override fun engineRowsVisible(visible: Boolean) { wantsEngineValues = visible }
            override fun restoreSettings() = runCatching { openBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                .getOrElse { toast(R.string.carlink_backup_failed) }

            override fun setAdvanced(setting: AdvancedSetting, value: String) {
                // An exact per-engine value replaces the unified preset: mark it Custom first so
                // the settings applier stops writing the preset over it.
                when (setting.overrides) {
                    Overrides.PICTURE -> vm.updateSettings { it.copy(picture = Picture.CUSTOM) }
                    Overrides.INTERFACE_SIZE -> vm.updateSettings { it.copy(interfaceSize = InterfaceSize.CUSTOM) }
                    Overrides.BOTTOM_BAR -> vm.updateSettings { it.copy(keepBottomBar = value == "0" || value == "2") }
                    null -> Unit
                }
                engineValues.value = engineValues.value.orEmpty() + (setting.id to value)
                // The ViewModel's scope, so leaving Settings never cancels a pending write.
                vm.viewModelScope.launch(Dispatchers.IO) { runCatching { writeEngineValue(access, setting, value) } }
            }
        }
    }

    // One look at the network list when Settings opens, off the main thread (never while drawing).
    val ethernetPresent by androidx.compose.runtime.produceState(false) {
        value = withContext(Dispatchers.IO) { com.carlink.core.connection.WiredNetwork.interfaceName(context) != null }
    }
    val bydCar = vehicle.profile == com.carlink.core.settings.VehicleProfile.BYD_DILINK
    val backgroundStartList = remember { com.carlink.app.entry.BydBackgroundStart.present(context) }
    // A quiet handshake: the car never asks the driver because Settings was opened.
    val carAccess by androidx.compose.runtime.produceState<com.shilapi.xcertplay.hud.BydAdbAccess.State?>(null, bydCar) {
        value = if (!bydCar) null else withContext(Dispatchers.IO) {
            runCatching { com.shilapi.xcertplay.hud.BydAdbAccess.checkState(context, mayAsk = false) }.getOrNull()
        }
    }
    val ui = SettingsUi(
        backgroundStartList = backgroundStartList, carAccess = carAccess,
        ethernetPresent = ethernetPresent,
        finishCount = finishCount, dimmer = dimmer,
        unified = unified, connection = connection, display = display,
        joinedWifi = network?.joinedSsid,
        // The BYD-only rows follow the car brand the driver chose (or the detected one).
        isByd = vehicle.profile == com.carlink.core.settings.VehicleProfile.BYD_DILINK,
        versionName = AppInfo.versionName,
        advancedValues = engineValues.value,
        overlayAllowed = overlayAllowed,
        carBrand = vehicle.brand,
        detectedBrand = vehicle.detected,
        // The module's own markers: the rows stay offered where a phone bonded to Android made the
        // probe call the module a likely false positive.
        stereoBluetoothExternal = stereoBluetooth?.moduleOnly?.blocksWireless == true,
        stereoBluetoothFyt = stereoBluetooth?.classification == com.carlink.core.detect.StereoBluetooth.FYT_MODULE,
        liveEngine = link.engine?.takeIf { link.stage == com.carlink.core.core.LinkStage.CONNECTED }
            ?.let { com.carlink.app.ui.components.engineName(it) },
        phones = home.phones,
        rootAvailable = rootAvailable,
        otherProjectionApps = otherApps?.apps.orEmpty(),
    )
    SettingsContent(ui, actions, onBack, page, onPage) { shown, modifier, toMenu ->
        when (shown) {
            MenuPage.DIAGNOSTICS -> DiagnosticsPane(vm, modifier, toMenu, openPage = onPage)
            else -> AboutPane(modifier, toMenu, unified.labUnlocked, onUnlockLab = { vm.updateSettings { it.copy(labUnlocked = true) } })
        }
    }
    if (askPasswords) BackupPasswordsDialog(onChoose = { include ->
        askPasswords = false
        withPasswords = include
        runCatching { saveBackup.launch("carlink-settings.json") }.onFailure { toast(R.string.carlink_backup_failed) }
    }, onDismiss = { askPasswords = false })
    pendingRestore?.let { backup ->
        RestoreConfirmDialog(backup, onConfirm = {
            pendingRestore = null
            vm.restoreSettings(backup)
            // Engine values go through the same writer as the Advanced rows (":aa" over IPC: off the main thread).
            vm.viewModelScope.launch(Dispatchers.IO) {
                backup.advanced.forEach { (id, value) ->
                    AdvancedSettings.all.firstOrNull { it.id == id }?.let { runCatching { writeEngineValue(access, it, value) } }
                }
                engineValues.value = readEngineValues(access)
            }
            toast(R.string.carlink_restore_done)
        }, onDismiss = { pendingRestore = null })
    }
    restoreError?.let { RestoreErrorDialog(it) { restoreError = null } }
}

/** An `su` binary on one of the usual paths. Never runs it (that would show the root manager's prompt). */
private fun suBinaryPresent(): Boolean =
    listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/sbin/su", "/vendor/bin/su", "/data/adb/magisk",
        "/data/adb/ksu", "/data/adb/ap").any { runCatching { java.io.File(it).exists() }.getOrDefault(false) }

/** A backup file's text, refusing anything larger than a backup can be. Blocking. */
private fun readSmallText(context: android.content.Context, uri: android.net.Uri): String {
    val limit = 256 * 1024
    val bytes = context.contentResolver.openInputStream(uri)!!.use { input ->
        val buffer = ByteArray(limit + 1)
        var n = 0
        while (n < buffer.size) { val read = input.read(buffer, n, buffer.size - n); if (read < 0) break; n += read }
        require(n <= limit) { "file too large" }
        buffer.copyOf(n)
    }
    return String(bytes, Charsets.UTF_8)
}

private const val ENGINE_REREAD_DELAY_MS = 500L

/** Every Advanced and Lab value as the row encodes it. Blocking (IPC to ":aa"). */
internal fun readEngineValues(access: EngineAccess): Map<String, String> {
    runCatching { access.loadAndroidAuto() }
    return AdvancedSettings.all.mapNotNull { setting ->
        runCatching {
            setting.id to when (val control = setting.control) {
                is Control.Toggle -> control.read(access).toString()
                is Control.Choice -> control.read(access)
            }
        }.getOrNull()
    }.toMap()
}

/** Blocking (IPC to ":aa" for Android Auto settings). */
internal fun writeEngineValue(access: EngineAccess, setting: AdvancedSetting, value: String) {
    when (val control = setting.control) {
        is Control.Toggle -> control.write(access, value.toBoolean())
        is Control.Choice -> control.write(access, value)
    }
}


/**
 * Stateless Settings, used by the screen, previews and the screenshot gallery: the menu's frame
 * ([MenuFrame]) with a category's page in it. Each category ends in an "Advanced" entry that opens
 * its engine settings with a CarPlay | Android Auto tab. [other] draws Diagnostics and About.
 *
 * [initialAdvanced] opens the page's Advanced view on that engine (gallery, previews).
 */
@Composable
internal fun SettingsContent(
    ui: SettingsUi,
    actions: SettingsActions,
    onBack: () -> Unit,
    page: MenuPage? = null,
    onPage: (MenuPage?) -> Unit = {},
    initialSheet: String? = null,
    initialAdvanced: Engine? = null,
    /** The page's first visible list item (the gallery shows groups below the fold). */
    initialItem: Int = 0,
    other: @Composable (MenuPage, Modifier, (() -> Unit)?) -> Unit = { _, _, _ -> },
) = FlowMaterial {
    var sheet by rememberSaveable { mutableStateOf(initialSheet) }
    // The Advanced view open on the page, and the engine its tab shows.
    var advanced by rememberSaveable(page) { mutableStateOf(initialAdvanced != null) }
    var engine by rememberSaveable { mutableStateOf(initialAdvanced ?: liveEngineOf(ui) ?: Engine.CARPLAY) }
    LaunchedEffect(advanced) { actions.engineRowsVisible(advanced) }

    MenuFrame(page, onPage, onBack, ui.liveEngine, actions::returnToProjection) { shown, modifier, toMenu ->
        val category = shown.category ?: return@MenuFrame other(shown, modifier, toMenu)
        val engines = advancedEngines(category, ui.unified.labUnlocked)
        SettingsPane(category, advanced, ui, actions, modifier, openSheet = { sheet = it }, openAdvanced = { advanced = true },
            closeAdvanced = { advanced = false }, engines = engines, engine = if (engine in engines) engine else engines.firstOrNull(),
            onEngine = { engine = it }, toMenu = toMenu, initialItem = initialItem)
    }
    SettingsSheetHost(sheet, ui, actions, onDismiss = { sheet = null })
}

private fun liveEngineOf(ui: SettingsUi): Engine? = when (ui.liveEngine) {
    null -> null
    "CarPlay" -> Engine.CARPLAY
    else -> Engine.ANDROID_AUTO
}

/** One category: its title (or the way back from Advanced), then its groups. */
@Composable
private fun SettingsPane(
    category: SettingsCategory, advanced: Boolean, ui: SettingsUi, actions: SettingsActions, modifier: Modifier,
    openSheet: (String) -> Unit, openAdvanced: () -> Unit, closeAdvanced: () -> Unit,
    engines: List<Engine>, engine: Engine?, onEngine: (Engine) -> Unit, toMenu: (() -> Unit)?, initialItem: Int,
) {
    val s = flowSizes
    // Inside the frame's own Back: it closes the Advanced view before it leaves the page.
    BackHandler(enabled = advanced, onBack = closeAdvanced)
    val title = stringResource(when {
        !advanced -> category.title
        category.onScreen == SettingsCategory.DISPLAY -> R.string.carlink_settings_picture_more
        else -> R.string.carlink_settings_advanced
    })
    val up = if (advanced) stringResource(category.title) to closeAdvanced else toMenu?.let { stringResource(R.string.carlink_settings_title) to it }
    val tabs: (@Composable () -> Unit)? = if (advanced && engines.size > 1 && engine != null) ({
        Spacer(Modifier.height(s.gap))
        Box(Modifier.padding(horizontal = rowPadding)) {
            FlowSegmented(engines.map { it to com.carlink.app.ui.components.engineName(it) }, engine, onEngine)
        }
    }) else null
    MenuPane(title, modifier, up, rememberLazyListState(initialItem), tabs) {
        if (advanced) advancedPage(category, engine, ui, actions, openSheet, engineTitle = engines.size < 2)
        else categoryPage(category, ui, actions, openSheet, openAdvanced)
    }
}
