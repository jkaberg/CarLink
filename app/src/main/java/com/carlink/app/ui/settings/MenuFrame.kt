package com.carlink.app.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.carlink.app.R
import com.carlink.app.ui.Route
import com.carlink.app.ui.flow.ButtonStyle
import com.carlink.app.ui.flow.FlowButton
import com.carlink.app.ui.flow.FlowMaterial
import com.carlink.app.ui.flow.Hairline
import com.carlink.app.ui.flow.flowColors
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.flow.flowText
import com.carlink.app.ui.theme.CarMotion
import com.carlink.app.ui.theme.LocalLiteRendering
import com.carlink.app.ui.theme.LocalReduceMotion
import com.carlink.core.settings.SettingsCategory

/** Every page behind Home's cog, in menu order: the settings, then Diagnostics and About. */
enum class MenuPage(val route: Route, val category: SettingsCategory?, @param:StringRes val title: Int, @param:DrawableRes val icon: Int) {
    CONNECTION(SettingsCategory.CONNECTION),
    DISPLAY(SettingsCategory.DISPLAY),
    SOUND(SettingsCategory.SOUND),
    CAR(SettingsCategory.CAR),
    GENERAL(SettingsCategory.GENERAL),
    DIAGNOSTICS(Route.DIAGNOSTICS, null, R.string.carlink_settings_diagnostics, R.drawable.carlink_ic_monitor_heart),
    ABOUT(Route.ABOUT, null, R.string.carlink_settings_about, R.drawable.carlink_ic_info);

    constructor(category: SettingsCategory) : this(Route.SETTINGS, category, category.title, category.icon)

    companion object {
        /** The page showing [category] (Navigation's rows are on Car's page). */
        fun of(category: SettingsCategory): MenuPage = entries.first { it.category == category.onScreen }
    }
}

/**
 * The one frame around Settings, Diagnostics and About. Wide windows (from 720 dp) keep the menu
 * beside the page; narrow ones show the menu, then the page, and Back returns to the menu first.
 * What a live session adds has its own place at the menu's foot, so nothing moves when it comes or goes.
 *
 * [page] is null for the menu itself (narrow) or the first page (wide). [content] draws a page; its
 * last argument is the way back to the menu, null while the menu is beside it.
 */
@Composable
internal fun MenuFrame(
    page: MenuPage?, onPage: (MenuPage?) -> Unit, onBack: () -> Unit, liveEngine: String?, onReturn: () -> Unit,
    content: @Composable (MenuPage, Modifier, (() -> Unit)?) -> Unit,
) = FlowMaterial {
    val c = flowColors
    val s = flowSizes
    Box(Modifier.fillMaxSize().background(c.bg)) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val wide = maxWidth >= 720.dp
            val menuWidth = (if (isCar) 360.dp else 250.dp).coerceAtMost(maxWidth * 0.3f)
            BackHandler(enabled = !wide && page != null) { onPage(null) }
            if (wide) {
                val shown = page ?: MenuPage.CONNECTION
                Row(Modifier.fillMaxSize()) {
                    Menu(shown, onPage, onBack, liveEngine, onReturn,
                        Modifier.width(menuWidth).fillMaxHeight().padding(start = s.margin * 0.5f, end = s.gap))
                    Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
                    PageSwap(shown, Modifier.weight(1f).fillMaxHeight()) { content(it, Modifier.fillMaxSize(), null) }
                }
            } else {
                PageSwap(page, Modifier.fillMaxSize()) { current ->
                    if (current == null) Menu(null, onPage, onBack, liveEngine, onReturn, Modifier.fillMaxSize().padding(horizontal = s.margin * 0.6f))
                    else content(current, Modifier.fillMaxSize()) { onPage(null) }
                }
            }
        }
    }
}

/** The way out, every page, and the session's place. [selected] is null where the menu fills the window. */
@Composable
private fun Menu(selected: MenuPage?, onPage: (MenuPage) -> Unit, onBack: () -> Unit, liveEngine: String?, onReturn: () -> Unit, modifier: Modifier) {
    val s = flowSizes
    val first = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current.inputMode
    // Wheel and D-pad start on the selected page; touch never shows a ring.
    LaunchedEffect(inputMode) { if (selected != null && inputMode == InputMode.Keyboard) runCatching { first.requestFocus() } }
    // On a short window the chosen page's row may be below the fold.
    val chosen = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) {
        // Laid out first: before that there is nowhere to scroll to.
        withFrameNanos {}
        if (selected != null) chosen.bringIntoView()
    }
    Column(modifier.focusRestorer().focusGroup()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = s.gap),
            verticalArrangement = Arrangement.spacedBy(if (isCar) 6.dp else 4.dp)) {
            RailTile(stringResource(R.string.carlink_settings_title), R.drawable.carlink_ic_arrow_back, false, onBack)
            MenuPage.entries.forEach { page ->
                if (page == MenuPage.CONNECTION) Spacer(Modifier.height(s.gap * 0.5f))
                if (page == MenuPage.DIAGNOSTICS) Hairline()
                RailTile(stringResource(page.title), page.icon, page == selected, { onPage(page) },
                    if (page == selected) Modifier.bringIntoViewRequester(chosen).focusRequester(first) else Modifier,
                    trailingIcon = R.drawable.carlink_ic_chevron_right.takeIf { selected == null })
            }
        }
        Hairline()
        Box(Modifier.fillMaxWidth().height(s.button * 0.8f + s.gap * 1.5f), contentAlignment = Alignment.CenterStart) {
            if (liveEngine != null) {
                FlowButton(stringResource(R.string.carlink_home_return, liveEngine), ButtonStyle.SOLID, onReturn, Modifier.fillMaxWidth(),
                    compact = true, sidePadding = 8.dp)
            } else {
                Text(stringResource(R.string.carlink_diag_idle_title), Modifier.padding(horizontal = rowPadding), style = flowText(s.label),
                    color = flowColors.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Swaps the page: a short fade, none on lite rendering or with "Remove animations". */
@Composable
private fun <T> PageSwap(target: T, modifier: Modifier, content: @Composable (T) -> Unit) {
    val still = LocalReduceMotion.current || LocalLiteRendering.current
    AnimatedContent(target, modifier, transitionSpec = {
        if (still) EnterTransition.None togetherWith ExitTransition.None
        else fadeIn(tween(CarMotion.SHORT)) togetherWith fadeOut(tween(CarMotion.SHORT / 2))
    }, label = "menu-page") { content(it) }
}

/**
 * A page of the menu: its title, then its groups as a lazy list. [up] is the row above the title that
 * leads back (the menu, or the page an Advanced view belongs to); [under] sits below the title.
 */
@Composable
internal fun MenuPane(
    title: String, modifier: Modifier, up: Pair<String, () -> Unit>?,
    state: LazyListState = rememberLazyListState(), under: (@Composable () -> Unit)? = null, content: LazyListScope.() -> Unit,
) {
    val s = flowSizes
    // Room for the focus ring around rows: the list clips at its edges.
    LazyColumn(modifier.focusRestorer().focusGroup(), state = state,
        contentPadding = PaddingValues(start = s.margin * 0.6f, end = s.endMargin, top = s.gap, bottom = s.gap * 2)) {
        item("title") {
            Column(Modifier.padding(bottom = s.gap)) {
                if (up != null) {
                    SettingsRow(up.first, onClick = up.second, role = Role.Button, icon = R.drawable.carlink_ic_arrow_back)
                    Spacer(Modifier.height(s.gap * 0.5f))
                }
                Text(title, Modifier.padding(start = rowPadding).semantics { heading() }, style = flowText(s.heading), color = flowColors.fg)
                under?.invoke()
            }
        }
        content()
    }
}
