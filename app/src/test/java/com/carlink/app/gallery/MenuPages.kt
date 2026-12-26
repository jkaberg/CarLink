package com.carlink.app.gallery

import androidx.compose.runtime.Composable
import com.carlink.app.ui.about.AboutContent
import com.carlink.app.ui.about.AboutFacts
import com.carlink.app.ui.about.AboutSheet
import com.carlink.app.ui.about.AboutUpdatesUi
import com.carlink.app.ui.about.previewUpdates
import com.carlink.app.ui.diagnostics.DiagnosticsActions
import com.carlink.app.ui.diagnostics.DiagnosticsContent
import com.carlink.app.ui.diagnostics.DiagnosticsUi
import com.carlink.app.ui.settings.MenuFrame
import com.carlink.app.ui.settings.MenuPage

/** Diagnostics as the driver sees it: a page beside the menu, or after it on a narrow window. */
@Composable
internal fun DiagnosticsPage(ui: DiagnosticsUi, actions: DiagnosticsActions, live: String? = null, initialItem: Int = 0) =
    MenuFrame(MenuPage.DIAGNOSTICS, {}, {}, live, {}) { _, modifier, toMenu ->
        DiagnosticsContent(ui, actions, modifier, toMenu, initialItem = initialItem)
    }

@Composable
internal fun AboutPage(facts: AboutFacts, initialSheet: AboutSheet = AboutSheet.NONE, updates: AboutUpdatesUi = previewUpdates, initialItem: Int = 0) =
    MenuFrame(MenuPage.ABOUT, {}, {}, null, {}) { _, modifier, toMenu ->
        AboutContent(facts, modifier, toMenu, initialSheet, updates, initialItem = initialItem)
    }
