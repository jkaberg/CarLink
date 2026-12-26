package com.carlink.app.switcher

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.carlink.app.R
import com.carlink.app.ui.HomeActivity
import com.carlink.app.ui.UiPreferences
import com.carlink.app.ui.switcher.SwitchPromptCard
import com.carlink.app.ui.switcher.SwitcherActions
import com.carlink.app.ui.switcher.SwitcherButton
import com.carlink.app.ui.switcher.SwitcherOverlay
import com.carlink.app.ui.switcher.SwitcherStatus
import com.carlink.app.ui.switcher.SwitcherUi
import com.carlink.app.ui.switcher.switchCandidates
import com.carlink.app.ui.switcher.switcherStatus
import com.carlink.app.ui.theme.CarLinkTheme
import com.carlink.app.ui.theme.UiProfile
import com.carlink.app.ui.theme.UiProfileDetector
import com.carlink.core.connection.Connection
import com.carlink.core.connection.SessionRequest
import com.carlink.core.connection.SessionState
import com.carlink.core.connection.toLinkState
import com.carlink.core.core.Engine
import com.carlink.core.detect.PairedPhone
import com.carlink.core.detect.PhonesRepository
import com.carlink.core.settings.UnifiedSettingsStore
import com.carlink.core.settings.WheelAction
import com.carlink.core.settings.WheelKeyBroadcasts
import com.shilapi.xcertplay.CarPlayHostActivity
import com.shilapi.xcertplay.CarPlayHostIntegration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * The floating switcher (main process, main thread): a movable round button over the projection,
 * the list of phones it opens (ui/switcher) and the "Switch to …?" prompt. All are
 * TYPE_APPLICATION_OVERLAY windows owned by this process.
 *
 * Why the main process owns them, also over Android Auto (whose activity runs in ":aa"): the
 * session ([Connection]), the paired phones ([PhonesRepository]) and CarLink's settings all live
 * here, and an overlay window belongs to the app, not to an activity, so it can float over any
 * process's activity. ":aa" only reports when its projection is resumed and when the driver
 * pressed the learned "CarLink controls" button ([ProjectionVisibility]).
 *
 * Why the panel is an overlay window too, not a transparent activity: starting an activity would
 * pause the projection activity underneath (CarPlay's host and DiAuto react to pause), take the
 * driver out of the projection's task, and need its own task/affinity handling. The panel has no
 * text field, so it needs no keyboard; a focusable overlay receives Back and the wheel, and its
 * full-screen window catches taps outside the card.
 */
object SwitcherController {
    private const val TAG = "CarLink-Switcher"
    private const val PREFS = "carlink_switcher"
    private const val IDLE_FADE_MS = 4_000L
    private const val IDLE_ALPHA = 0.55f

    private lateinit var app: Application
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var installed = false
    private var observingSession: Job? = null

    private var session: SessionState = SessionState.Idle
    private var front = FrontState()

    private var button: ButtonWindow? = null
    private var panel: PanelWindow? = null
    private var phones: PhonesRepository? = null
    private var phonesJob: Job? = null
    private var allPhones: List<PairedPhone> = emptyList()
    private var panelUi by mutableStateOf<SwitcherUi?>(null)
    /** What the button shows: its dot, and the ring while its panel is open. */
    private var buttonLook by mutableStateOf(ButtonLook(SwitcherStatus.OK, false))
    /** Where the panel's card opens (the button's spot, or where it would rest) and the screen it opens on. */
    private var anchor by mutableStateOf(Spot(0, 0))
    private var screenGeometry by mutableStateOf<ButtonGeometry?>(null)

    /** The session's "Switch to …?" offer (a second phone plugged in), and its prompt window. */
    private var pending: SessionRequest? = null
    private var prompt: PanelWindow? = null
    private var promptRequest by mutableStateOf<SessionRequest?>(null)
    private var promptDeadline = 0L
    private val autoDecline = Runnable {
        Log.i(TAG, "switch prompt unanswered; declining")
        Connection.get(app).declineSwitch()
    }

    private val windowContext: Context by lazy { createWindowContext() }
    private val windowManager: WindowManager by lazy { windowContext.getSystemService(WindowManager::class.java) }
    private val preferences by lazy { UiPreferences(app) }

    private val fade = Runnable { button?.animate()?.alpha(IDLE_ALPHA)?.setDuration(350)?.start() }
    private val panelIdle = Runnable {
        Log.i(TAG, "panel idle; closing")
        closePanel()
    }

    private data class ButtonLook(val status: SwitcherStatus, val active: Boolean)

    /** Main process, from Application.onCreate. */
    fun install(application: Application) {
        if (installed) return
        installed = true
        app = application
        ProjectionVisibility.installInMainProcess(application)
        scope.launch {
            ProjectionVisibility.front.collect { state ->
                front = state
                CarCallScreen.onFront(application, state.projections.isNotEmpty())
                if (state.projections.isNotEmpty()) NaviVolumeNotice.onProjection(application)
                // Any CarLink or projection activity means a session can exist; only then is the
                // session layer touched (creating it early would change its start-up behaviour).
                if (state.projections.isNotEmpty() || state.carLinkScreenInFront) observeSession()
                evaluate()
            }
        }
        // The learned "CarLink controls" wheel button: CarPlay's screen hands it over here, Android Auto's from ":aa".
        // A press the stereo also broadcast (handed to CarPlay by WheelKeyBroadcasts) acts once.
        CarPlayHostIntegration.hostKey = { event -> WheelKeyBroadcasts.duplicateOnCarPlay(event) || hostKey(event) }
        WheelKeyBroadcasts.installForCarPlay(application) { it is CarPlayHostActivity }
        ContextCompat.registerReceiver(application, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = onWheelKey()
        }, IntentFilter(ProjectionVisibility.ACTION_CONTROLS_KEY), ContextCompat.RECEIVER_NOT_EXPORTED)
        application.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                // Window metrics follow the rotation a moment later than the callback.
                main.post { relayout() }
            }
            @Deprecated("Deprecated in Java") override fun onLowMemory() = Unit
        })
    }

    /** The driver changed the setting (Settings › General). */
    fun onSettingChanged() {
        if (installed) evaluate()
    }

    private fun observeSession() {
        if (observingSession != null) return
        val connection = Connection.get(app)
        scope.launch {
            connection.pendingSwitch.collect { request ->
                pending = request
                evaluate()
            }
        }
        observingSession = scope.launch {
            connection.state.collect { state ->
                session = state
                ProjectionVisibility.forgetDeadEngineProcess(app)
                evaluate()
            }
        }
    }

    /** The last show decision and its inputs, logged on change so a hidden button can be explained. */
    private var lastDecision: String? = null
    private var lastLoggedShow = false

    private fun canDrawOverlays() = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(app)

    private fun panelMayShow() =
        SwitcherRules.panelMayShow(session, front.projections, front.carLinkScreenInFront, canDrawOverlays())

    private fun evaluate() {
        val request = pending
        if (request != null && SwitcherRules.shouldShowSwitchPrompt(request, canDrawOverlays(), front.home)) showPrompt(request)
        else removePrompt()
        // The prompt is the one question on screen: the panel steps aside while it asks.
        if (panel != null && (prompt != null || !panelMayShow())) closePanel(reevaluate = false)
        val show = SwitcherRules.shouldShow(session, front.projections, front.carLinkScreenInFront,
            canDrawOverlays(), preferences.floatingSwitcher, panelOpen = panel != null)
        val inputs = "show=$show phase=${(session as? SessionState.Active)?.phase?.javaClass?.simpleName} " +
            "projections=${front.projections} carLinkInFront=${front.carLinkScreenInFront} overlay=${canDrawOverlays()} " +
            "enabled=${preferences.floatingSwitcher} panel=${panel != null} prompt=${prompt != null}"
        if (inputs != lastDecision) {
            lastDecision = inputs
            Log.i(TAG, inputs)
            // The shared log only gets decisions that show the button or hide it: CarLink moving to
            // the front and back with nothing to show filled reports with noise (issue #2).
            if (show || lastLoggedShow) com.carlink.core.diagnostics.EventLog.add("Switcher", inputs)
            lastLoggedShow = show
        }
        if (show) showButton() else removeButton()
        refreshLook()
        refreshPanel()
    }

    private fun sessionEngine(): Engine? = session.engine

    // ---- Button -------------------------------------------------------------------------------

    private fun showButton() {
        if (button != null) return
        val geometry = geometry()
        val spot = restore(geometry)
        val view = ButtonWindow(themedContext(), windowManager, geometry.button, spot, buttonCallbacks) {
            Themed { buttonLook.let { SwitcherButton(it.status, it.active) } }
        }
        view.contentDescription = app.getString(R.string.carlink_home_switch_phone_heading)
        runCatching { view.show() }.onFailure {
            Log.w(TAG, "cannot add the button", it)
            return
        }
        button = view
        anchor = spot
        wake()
    }

    private fun removeButton() {
        main.removeCallbacks(fade)
        button?.remove()
        button = null
    }

    private val buttonCallbacks = object : ButtonWindow.Callbacks {
        override fun onTap() = if (panel != null) closePanel() else openPanel(wheel = false)
        override fun onTouchStart() = wake()
        override fun onDrag(x: Int, y: Int): Spot = geometry().clampDrag(x, y)
        override fun onRelease(x: Int, y: Int) {
            val geometry = geometry()
            val spot = geometry.snapClear(x, y)
            button?.moveTo(spot.x, spot.y)
            anchor = spot
            store(geometry, spot)
            wake()
        }
    }

    /** The dot and the ring follow the session; a dot that needs the driver keeps the button at full strength. */
    private fun refreshLook() {
        val look = ButtonLook(switcherStatus(session.toLinkState(), prompting = prompt != null), active = panel != null)
        if (look == buttonLook) return
        buttonLook = look
        wake()
    }

    /** Full opacity now; fades to [IDLE_ALPHA] after [IDLE_FADE_MS] without a touch, unless something needs the driver. */
    private fun wake() {
        val view = button ?: return
        view.animate().cancel()
        view.alpha = 1f
        main.removeCallbacks(fade)
        val needsDriver = buttonLook.active || buttonLook.status != SwitcherStatus.OK
        if (!needsDriver) main.postDelayed(fade, IDLE_FADE_MS)
    }

    private fun relayout() {
        val geometry = geometry()
        screenGeometry = geometry
        val spot = restore(geometry)
        button?.moveTo(spot.x, spot.y)
        anchor = spot
    }

    // ---- Wheel --------------------------------------------------------------------------------

    private fun controlsKey(): Int? = UnifiedSettingsStore(app).load().wheelKeys[WheelAction.CARLINK]

    /** CarPlay's screen asks first (DiPlay's hostKey hook): the learned "CarLink controls" button is CarLink's, never the phone's. */
    private fun hostKey(event: KeyEvent): Boolean {
        val toggles = controlsKeyToggles(controlsKey(), event.keyCode, event.action == KeyEvent.ACTION_UP, event.isCanceled) ?: return false
        if (toggles) main.post { onWheelKey() }
        return true
    }

    private val wheelGate = ToggleGate()

    /**
     * "CarLink controls" pressed over a projection or in the open panel: opens the panel focused on its
     * first row, or closes it. Every delivery of the button comes here, so a press that arrives twice
     * (see [ToggleGate]) cannot close and reopen the panel.
     */
    private fun onWheelKey() {
        if (!installed || !wheelGate.accept(SystemClock.uptimeMillis())) return
        when {
            panel != null -> closePanel()
            prompt != null -> Unit
            else -> openPanel(wheel = true)
        }
    }

    // ---- Panel --------------------------------------------------------------------------------

    private fun openPanel(wheel: Boolean) {
        if (panel != null || !panelMayShow()) return
        if (sessionEngine() == null) return
        val geometry = geometry()
        screenGeometry = geometry
        anchor = button?.spot ?: restore(geometry)
        val repository = PhonesRepository(app).also { it.start() }
        phones = repository
        allPhones = repository.phones.value
        panelUi = SwitcherUi(session.toLinkState(), candidates(), wheel)
        val view = PanelWindow(themedContext(), windowManager, place = null, onBack = { closePanel() }, onClose = ::onWheelKey,
            onActivity = ::restartPanelIdle, keyFor = { code -> panelKey(UnifiedSettingsStore(app).load().wheelKeys, code) }) {
            Themed {
                val shown = panelUi ?: return@Themed
                val screen = screenGeometry ?: return@Themed
                SwitcherOverlay(shown, panelActions, anchor, screen.button, screen.insets, onOutside = { closePanel() })
            }
        }
        runCatching { view.show() }.onFailure {
            Log.w(TAG, "cannot add the panel", it)
            repository.stop()
            phones = null
            panelUi = null
            return
        }
        panel = view
        restartPanelIdle()
        phonesJob = scope.launch {
            repository.phones.collect { list ->
                allPhones = list
                refreshPanel()
            }
        }
        evaluate()
    }

    private fun restartPanelIdle() {
        main.removeCallbacks(panelIdle)
        if (panel != null) main.postDelayed(panelIdle, SwitcherRules.PANEL_IDLE_MS)
    }

    private fun candidates(): List<PairedPhone> {
        val request = when (val s = session) {
            is SessionState.Active -> s.request
            is SessionState.Failed -> s.request
            else -> return emptyList()
        }
        return switchCandidates(allPhones, request.phoneAddress, request.phoneName)
    }

    /** The session moved on (a reconnect, a failure, a new phone in the list): the open panel follows it. */
    private fun refreshPanel() {
        panelUi = panelUi?.copy(link = session.toLinkState(), otherPhones = candidates())
    }

    private fun closePanel(reevaluate: Boolean = true) {
        val view = panel ?: return
        panel = null
        main.removeCallbacks(panelIdle)
        phonesJob?.cancel()
        phonesJob = null
        phones?.stop()
        phones = null
        view.remove()
        panelUi = null
        if (reevaluate) evaluate()
    }

    private val panelActions = object : SwitcherActions {
        override fun switchTo(phone: PairedPhone) {
            closePanel()
            Connection.get(app).connect(phone.address, phone.kind, phone.name)
        }

        override fun retry() {
            closePanel()
            Connection.get(app).retry()
        }

        override fun addPhone() = open(HomeActivity.intent(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))

        override fun pairPhone() {
            closePanel()
            com.carlink.app.entry.BluetoothPairing.open(app)
        }

        // As the car tile does: Back goes to CarLink's Home.
        override fun openSettings() = open(HomeActivity.carSettingsIntent(app))

        private fun open(intent: Intent) {
            closePanel()
            runCatching { app.startActivity(intent) }.onFailure { Log.w(TAG, "cannot open CarLink", it) }
        }
    }

    // ---- Switch prompt ------------------------------------------------------------------------

    private fun showPrompt(request: SessionRequest) {
        if (prompt != null) {
            if (promptRequest != request) {
                promptRequest = request
                restartAutoDecline()
            }
            return
        }
        closePanel(reevaluate = false)
        promptRequest = request
        val geometry = geometry()
        screenGeometry = geometry
        anchor = button?.spot ?: restore(geometry)
        restartAutoDecline()
        val gap = (16 * canvasDensity(min(geometry.screenWidth, geometry.screenHeight))).toInt()
        val view = PanelWindow(themedContext(), windowManager,
            place = { w, h -> panelSpot(anchor, geometry.button, w, h, geometry.screenWidth, geometry.screenHeight, geometry.insets, gap) },
            onBack = ::declineSwitch, keyFor = { code ->
                // A stray wheel press must not answer the question: the controls button does nothing here.
                if (code == controlsKey()) PanelKey.Pass else panelKey(UnifiedSettingsStore(app).load().wheelKeys, code)
            }) {
            Themed {
                val asked = promptRequest ?: return@Themed
                val current = sessionEngine() ?: if (asked.engine == Engine.CARPLAY) Engine.ANDROID_AUTO else Engine.CARPLAY
                // Room for the card's shadow inside its own window.
                SwitchPromptCard(
                    phoneName = asked.phoneName ?: app.getString(R.string.carlink_switcher_phone_fallback),
                    newEngine = asked.engine, currentEngine = current, newTransport = asked.transport,
                    deadline = promptDeadline, totalMillis = SwitcherRules.SWITCH_PROMPT_TIMEOUT_MS,
                    onSwitch = ::acceptSwitch, onDecline = ::declineSwitch, modifier = Modifier.padding(20.dp),
                )
            }
        }
        runCatching { view.show() }.onFailure {
            Log.w(TAG, "cannot add the switch prompt", it)
            promptRequest = null
            main.removeCallbacks(autoDecline)
            return
        }
        prompt = view
    }

    private fun restartAutoDecline() {
        main.removeCallbacks(autoDecline)
        promptDeadline = SystemClock.uptimeMillis() + SwitcherRules.SWITCH_PROMPT_TIMEOUT_MS
        main.postDelayed(autoDecline, SwitcherRules.SWITCH_PROMPT_TIMEOUT_MS)
    }

    private fun removePrompt() {
        main.removeCallbacks(autoDecline)
        val view = prompt ?: return
        prompt = null
        promptRequest = null
        view.remove()
    }

    private fun acceptSwitch() {
        main.removeCallbacks(autoDecline)
        Connection.get(app).acceptSwitch()
    }

    private fun declineSwitch() {
        main.removeCallbacks(autoDecline)
        Connection.get(app).declineSwitch()
    }

    // ---- Geometry and theme -------------------------------------------------------------------

    private fun profile(): UiProfile = UiProfileDetector.detect(app, preferences.uiProfileMode)

    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        CarLinkTheme(profile(), preferences.themeMode, preferences.interfaceScale,
            com.carlink.app.ui.theme.RenderingPolicy.lite(app, preferences.renderingMode), content)
    }

    private fun themedContext(): Context = ContextThemeWrapper(windowContext, R.style.Theme_CarLink)

    /** The screen, its bars and the button's size, in pixels. */
    private fun geometry(): ButtonGeometry {
        val (width, height, insets) = screen()
        val unit = canvasDensity(min(width, height))
        return ButtonGeometry(width, height, button = (ButtonGeometry.TOUCH_DP * unit).toInt(),
            edge = (ButtonGeometry.EDGE_DP * unit).toInt(), rightHandDrive = UnifiedSettingsStore(app).load().rightHandDrive, insets = insets)
    }

    /** Pixels per CarLink dp, the same scale CarLinkTheme uses (car canvas: 810dp short side). */
    private fun canvasDensity(shortSidePx: Int): Float {
        val scale = preferences.interfaceScale.coerceIn(0.85f, 1.35f)
        return if (profile() == UiProfile.CAR) shortSidePx / 810f * scale else app.resources.displayMetrics.density * scale
    }

    @Suppress("DEPRECATION")
    private fun screen(): Triple<Int, Int, SafeInsets> {
        if (Build.VERSION.SDK_INT >= 30) {
            // A window context's current metrics are the area its overlay windows get: the display.
            val metrics = windowManager.currentWindowMetrics
            val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            return Triple(metrics.bounds.width(), metrics.bounds.height(),
                SafeInsets(bars.left, bars.top, bars.right, bars.bottom))
        }
        val real = DisplayMetrics().also { windowManager.defaultDisplay.getRealMetrics(it) }
        fun dimen(name: String) = app.resources.getIdentifier(name, "dimen", "android")
            .takeIf { it != 0 }?.let { app.resources.getDimensionPixelSize(it) } ?: 0
        return Triple(real.widthPixels, real.heightPixels,
            SafeInsets(top = dimen("status_bar_height"), bottom = dimen("navigation_bar_height")))
    }

    /** The stored spot for the running engine in this orientation, or the passenger-side default. */
    private fun restore(geometry: ButtonGeometry): Spot {
        val engine = sessionEngine() ?: promptRequest?.engine ?: return geometry.default()
        val key = SwitcherRules.positionKey(engine, geometry.landscape)
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains("x_$key")) return geometry.default()
        return geometry.fromFraction(prefs.getFloat("x_$key", 1f), prefs.getFloat("y_$key", ButtonGeometry.DEFAULT_Y))
    }

    private fun store(geometry: ButtonGeometry, spot: Spot) {
        val engine = sessionEngine() ?: return
        val key = SwitcherRules.positionKey(engine, geometry.landscape)
        val (fx, fy) = geometry.fractionOf(spot)
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat("x_$key", fx).putFloat("y_$key", fy).apply()
    }

    /** A window context for overlays (API 30+), so the windows follow the display's configuration. */
    private fun createWindowContext(): Context {
        if (Build.VERSION.SDK_INT < 30) return app
        val display = app.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return app
        return app.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    }
}
