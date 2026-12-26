package com.carlink.app.ui.settings

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.carlink.app.diagnostics.CheckFix
import com.carlink.app.diagnostics.CheckId
import com.carlink.app.diagnostics.CheckResult
import com.carlink.app.diagnostics.CheckStatus
import com.carlink.app.ui.diagnostics.DiagnosticsActions
import com.carlink.app.ui.diagnostics.DiagnosticsContent
import com.carlink.app.ui.diagnostics.DiagnosticsUi
import com.carlink.app.ui.diagnostics.previewLink
import com.carlink.app.ui.diagnostics.previewLog
import com.carlink.app.ui.theme.CarLinkTheme
import com.carlink.app.ui.theme.ThemeMode
import com.carlink.app.ui.theme.UiProfile
import com.carlink.core.core.LinkStage
import com.carlink.core.core.LinkState
import androidx.compose.ui.test.assertIsDisplayed
import com.carlink.app.ui.about.AboutContent
import com.carlink.app.ui.about.previewFacts
import com.carlink.app.ui.about.previewUpdates
import com.carlink.app.update.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The menu around Settings, Diagnostics and About, and Diagnostics' rows, keep their places. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MenuFrameTest {
    @get:Rule val rule = createComposeRule()

    private fun bounds(text: String): Rect = rule.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun menuStays(profile: UiProfile, page: MenuPage?) {
        var live by mutableStateOf<String?>(null)
        rule.setContent {
            CarLinkTheme(profile, ThemeMode.DARK) { SettingsContent(settingsPreviewUi().copy(liveEngine = live), SettingsPreviewActions, {}, page) }
        }
        val rows = listOf("Settings", "General", "Diagnostics", "About")
        val before = rows.map(::bounds)
        live = "CarPlay"
        rule.onNodeWithText("Return to CarPlay").assertExists()
        assertEquals(before, rows.map(::bounds))
    }

    @Test @Config(qualifiers = "w1440dp-h810dp-land-mdpi") fun theMenuStaysWhenASessionStarts() = menuStays(UiProfile.CAR, MenuPage.CONNECTION)
    @Test @Config(qualifiers = "w400dp-h860dp-port-mdpi") fun theListStaysWhenASessionStarts() = menuStays(UiProfile.HANDHELD, null)

    private fun diagnosticsStays(profile: UiProfile) {
        val waiting = DiagnosticsUi(LinkState.Idle, null, null, null, null, checkIds = CheckId.entries)
        val answered = CheckId.entries.map {
            when (it) {
                CheckId.OVERLAY -> CheckResult(it, CheckStatus.WARN, CheckFix.OpenOverlaySettings)
                CheckId.CARPLAY_AUTHENTICATION -> CheckResult(it, CheckStatus.FAIL)
                else -> CheckResult(it, CheckStatus.PASS, count = 1)
            }
        }
        var ui by mutableStateOf(waiting)
        rule.setContent { CarLinkTheme(profile, ThemeMode.DARK) { DiagnosticsContent(ui, object : DiagnosticsActions {}) } }
        val places = listOf("Checks", "Bluetooth", "Display over other apps", "Clock", "Live session", "Status", "Test call audio", "Connection log")
        val before = places.map { bounds(it).topLeft }
        val states = mapOf(
            "answered" to waiting.copy(checks = answered, log = previewLog()),
            "connecting" to waiting.copy(checks = answered, log = previewLog(), link = previewLink, attemptStartedAt = SystemClock.elapsedRealtime()),
            "failed" to waiting.copy(checks = answered, log = previewLog(),
                link = previewLink.copy(stage = LinkStage.FAILED, detail = "The phone did not join the car's Wi-Fi. ".repeat(8))),
        )
        states.forEach { (name, state) ->
            ui = state
            rule.waitForIdle()
            assertEquals(name, before, places.map { bounds(it).topLeft })
        }
    }

    // Taller than any screen, so every group is laid out at once.
    @Test @Config(qualifiers = "w1000dp-h6000dp-port-mdpi") fun diagnosticsRowsStayInTheCar() = diagnosticsStays(UiProfile.CAR)
    @Test @Config(qualifiers = "w400dp-h6000dp-port-mdpi") fun diagnosticsRowsStayOnAPhone() = diagnosticsStays(UiProfile.HANDHELD)

    @Test @Config(qualifiers = "w400dp-h860dp-port-mdpi") fun aNarrowPageLeadsBackToTheMenu() {
        var page by mutableStateOf<MenuPage?>(null)
        rule.setContent {
            CarLinkTheme(UiProfile.HANDHELD, ThemeMode.DARK) { SettingsContent(settingsPreviewUi(), SettingsPreviewActions, {}, page, { page = it }) }
        }
        rule.onNodeWithText("General").performClick()
        rule.waitForIdle()
        assertEquals(MenuPage.GENERAL, page)
        rule.onNodeWithText("Settings").performClick()
        rule.waitForIdle()
        assertEquals(null, page)
    }

    /** About's rows while an update check runs and answers, in a narrow split window. */
    @Test @Config(qualifiers = "w480dp-h1600dp-port-mdpi") fun aboutStaysWhileItChecks() {
        var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        rule.setContent { CarLinkTheme(UiProfile.CAR, ThemeMode.DARK) { AboutContent(previewFacts, updates = previewUpdates.copy(state = state)) } }
        val rows = listOf("Automatically check for updates", "Get test versions")
        val before = rows.map(::bounds)
        listOf(UpdateState.Checking, UpdateState.UpToDate, UpdateState.CheckFailed(rateLimited = true), UpdateState.CheckFailed(rateLimited = false)).forEach {
            state = it
            rule.mainClock.advanceTimeBy(500)
            assertEquals("$it", before, rows.map(::bounds))
        }
    }

    @Test @Config(qualifiers = "w860dp-h400dp-land-mdpi") fun theChosenPageIsInViewOnAShortWindow() {
        rule.setContent { CarLinkTheme(UiProfile.HANDHELD, ThemeMode.DARK) { MenuFrame(MenuPage.ABOUT, {}, {}, null, {}) { _, _, _ -> } } }
        rule.waitForIdle()
        rule.onNodeWithText("About").assertIsDisplayed()
    }
}
