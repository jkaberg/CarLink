package com.carlink.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import com.carlink.core.settings.WheelAction
import com.carlink.app.ui.home.HomeScreen
import com.carlink.app.ui.settings.MenuPage
import com.carlink.app.ui.settings.SettingsScreen
import com.carlink.app.ui.theme.CarMotion
import com.carlink.app.ui.theme.LocalReduceMotion
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.carlink.core.core.LinkStage

/** CarLink's screens. Home is the hub; everything is one level below it. */
enum class Route {
    HOME, SETTINGS, DIAGNOSTICS, ABOUT,
    /** First-time setup from its welcome (first launch, Settings › General › Set up again). */
    SETUP,
    /** The setup's finish-up list (Home's "Finish setup" card). */
    SETUP_FINISH,
}

/** Settings, Diagnostics and About: pages of one menu, drawn in one frame. */
internal val Route.inMenu: Boolean get() = this == Route.SETTINGS || this == Route.DIAGNOSTICS || this == Route.ABOUT

/**
 * Where an update offer ("Version x is available") may open: Home and About. Setup, Settings and
 * Diagnostics are never covered by it; a download the driver started shows anywhere.
 */
internal fun offersUpdateOn(route: Route) = route == Route.HOME || route == Route.ABOUT

/**
 * A wheel knob in CarLink's own screens (#106): when the driver learned Left and Right but not Up and
 * Down, the two keys are a knob's turns, so they step focus to the previous (-1) or next (+1) element
 * in reading order; a real four-way pad (Up and Down learned too) keeps plain directional moves (0).
 */
internal fun knobStep(keys: Map<WheelAction, Int>, keyCode: Int): Int {
    if (WheelAction.UP in keys || WheelAction.DOWN in keys) return 0
    return when (keyCode) {
        keys[WheelAction.LEFT] -> -1
        keys[WheelAction.RIGHT] -> 1
        else -> 0
    }
}

@Composable
fun CarLinkApp(vm: CarLinkViewModel, onExitToCarHome: () -> Unit) {
    // Back stack of routes; Home is always at the bottom. The first-time setup runs over Home at
    // the first launch (and when the driver asks); Home still asks for permissions inline.
    var stack by rememberSaveable { mutableStateOf(if (vm.setupNeeded()) listOf(Route.HOME, Route.SETUP) else listOf(Route.HOME)) }
    // The menu's page (Settings, Diagnostics, About share one frame); null is the menu itself.
    var menuPage by rememberSaveable { mutableStateOf<MenuPage?>(null) }
    val route = stack.last()
    // Written during composition's apply step, so the first frame of a first-launch setup is already known.
    androidx.compose.runtime.SideEffect { vm.route.value = route }
    val openPage: (MenuPage?) -> Unit = { page ->
        menuPage = page
        stack = stack.filterNot { it.inMenu } + (page?.route ?: Route.SETTINGS)
    }
    val navigate: (Route) -> Unit = { target ->
        when {
            target.inMenu -> openPage(MenuPage.entries.firstOrNull { it.category == null && it.route == target })
            target == Route.HOME -> stack = listOf(Route.HOME)
            target != route -> stack = stack + target
        }
    }
    // The car tile in CarPlay / Android Auto (HomeActivity) opens Settings over the live session.
    // Back from there goes to Home, which has Return to CarPlay as Settings does (#130).
    val fromCar by vm.settingsFromCar.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    LaunchedEffect(fromCar) { if (fromCar && route != Route.SETTINGS) navigate(Route.SETTINGS) }
    val back: () -> Unit = {
        if (route.inMenu) vm.settingsFromCar.value = false
        stack = if (stack.size > 1) stack.dropLast(1) else listOf(Route.HOME)
    }

    BackHandler(enabled = route != Route.HOME) { back() }
    // A failure on Home: Back closes it first (the screen's own "Back" button does the same); a second Back leaves.
    BackHandler(enabled = route == Route.HOME) {
        if (link.stage == LinkStage.FAILED) vm.dismissFailure() else onExitToCarHome()
    }

    // A short cross-fade, or none on lite rendering and with "Remove animations": a full-screen
    // slide and fade per route was the most expensive frame CarLink drew on weak head units.
    val still = LocalReduceMotion.current || com.carlink.app.ui.theme.LocalLiteRendering.current
    // A Surface (not a plain background) so every screen's text defaults to onBackground.
    androidx.compose.material3.Surface(
        Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        // Every screen draws its atmosphere behind the system bars and pads its own content.
        val wheelKeys = vm.unified.collectAsStateWithLifecycle().value.wheelKeys
        val focusManager = LocalFocusManager.current
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val step = knobStep(wheelKeys, event.nativeKeyEvent.keyCode)
            if (step == 0) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown) {
                focusManager.moveFocus(if (step < 0) FocusDirection.Previous else FocusDirection.Next)
            }
            true
        }) {
            AnimatedContent(
                targetState = route,
                contentKey = { if (it.inMenu) Route.SETTINGS else it },
                transitionSpec = {
                    if (still) EnterTransition.None togetherWith ExitTransition.None
                    else fadeIn(tween(CarMotion.SHORT)) togetherWith fadeOut(tween(CarMotion.SHORT / 2))
                },
                label = "route",
            ) { current ->
                when (current) {
                    Route.HOME -> HomeScreen(vm, navigate = navigate, openSettings = { openPage(MenuPage.of(it)) })
                    Route.SETTINGS, Route.DIAGNOSTICS, Route.ABOUT ->
                        SettingsScreen(vm, menuPage, onPage = openPage, onBack = back, navigate = navigate)
                    Route.SETUP, Route.SETUP_FINISH -> com.carlink.app.ui.setup.SetupScreen(vm,
                        start = when (current) {
                            Route.SETUP_FINISH -> com.carlink.app.ui.setup.SetupStep.DONE
                            else -> com.carlink.app.ui.setup.SetupStep.HELLO
                        },
                        onExit = { stack = listOf(Route.HOME) })
                }
            }
        }
    }
}
