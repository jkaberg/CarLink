package com.carlink.app.ui.home

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.carlink.app.gallery.HomeFakes
import com.carlink.app.gallery.HomeFakes.connecting
import com.carlink.app.gallery.HomeFakes.failed
import com.carlink.app.gallery.HomeFakes.iphone
import com.carlink.app.gallery.HomeFakes.pixel
import com.carlink.app.gallery.HomeFakes.ui
import com.carlink.app.ui.theme.CarLinkTheme
import com.carlink.app.ui.theme.ThemeMode
import com.carlink.app.ui.theme.UiProfile
import com.carlink.core.connection.DETAIL_PHONE_NOT_ANSWERING
import com.carlink.core.connection.PairingSession
import com.carlink.core.connection.SessionRequest
import com.carlink.core.core.Engine
import com.carlink.core.core.LinkNotice
import com.carlink.core.core.LinkNoticeKind
import com.carlink.core.core.LinkProblem
import com.carlink.core.core.LinkStage
import com.carlink.core.core.LinkState
import com.carlink.core.core.PhoneKind
import com.carlink.core.core.Transport
import com.carlink.core.detect.BluetoothAvailability
import com.carlink.core.detect.PairedPhone
import com.carlink.core.detect.StereoBluetooth
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Home's title and cards keep their places whatever happens: only words, outlines and pictures change. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HomeStageTest {
    @get:Rule val rule = createComposeRule()
    private var shown by mutableStateOf(ui())
    private val done = mutableListOf<String>()
    private val actions = object : HomeActions {
        override fun connect(phone: PairedPhone) { done += "connect ${phone.name}" }
        override fun switchTo(phone: PairedPhone) { done += "switch ${phone.name}" }
        override fun returnToProjection() { done += "open" }
        override fun disconnect() { done += "disconnect" }
        override fun retry() { done += "retry" }
        override fun acceptSwitch() { done += "accept" }
        override fun requestPermissions() { done += "allow" }
    }

    private val connected = LinkState(LinkStage.CONNECTED, Engine.CARPLAY, Transport.WIRELESS, iphone.name, 4, 4)
    private val second = SessionRequest(Engine.ANDROID_AUTO, Transport.USB, pixel.address, pixel.name)

    private fun states(phones: List<PairedPhone>): Map<String, HomeUi> {
        fun at(link: LinkState = LinkState.Idle) = ui(link = link, phones = phones)
        return linkedMapOf(
            "ready" to at(),
            "permission" to at().copy(permissionsNeeded = true),
            "Bluetooth off" to ui(phones = phones, bluetooth = BluetoothAvailability.OFF),
            "cable only" to ui(phones = phones, stereo = StereoBluetooth.EXTERNAL_UNKNOWN),
            "connecting" to at(connecting(1)),
            "missed" to at(connecting(1)).let { it.copy(home = it.home.copy(missed = setOf(pixel.address))) },
            "not answering" to at(connecting(1).copy(stage = LinkStage.WAITING, detail = DETAIL_PHONE_NOT_ANSWERING)),
            "no picture" to at(connecting(4, notice = LinkNotice(LinkNoticeKind.NO_PICTURE))),
            "connected" to at(connected),
            "adding" to at().copy(adding = AddingPhone(PairingSession.State.Waiting("DiLink-4821"))),
            "adding, not visible" to at().copy(adding = AddingPhone(PairingSession.State.Waiting("DiLink-4821"), visible = false)),
            "adding, pairing" to at().copy(adding = AddingPhone(PairingSession.State.Pairing("Kim"))),
            "adding, unknown kind" to at().copy(adding = AddingPhone(PairingSession.State.Paired("11:22:33:44:55:66", "Kim", PhoneKind.UNKNOWN))),
            "updating" to at().copy(updating = 0.4f),
            "second phone" to at(connected).copy(pendingSwitch = second),
        ) + LinkProblem.entries.associate { "failed $it" to at(failed(it)) }
    }

    private fun bounds(cards: Int): List<Rect> {
        fun box(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().let {
            Rect(it.positionInRoot, Size(it.size.width.toFloat(), it.size.height.toFloat()))
        }
        // The title is as wide as its words; its place and height must not change.
        return listOf(box(TAG_TITLE).let { Rect(it.left, it.top, it.left, it.bottom) }) + (0 until cards).map { box(TAG_CARD + it) }
    }

    private fun nothingMoves(profile: UiProfile, phones: List<PairedPhone>) {
        val states = states(phones)
        shown = states.getValue("ready")
        rule.mainClock.autoAdvance = false
        rule.setContent { CarLinkTheme(profile, ThemeMode.DARK) { HomeContent(shown, actions) } }
        rule.mainClock.advanceTimeBy(500)
        val before = bounds(phones.size + 1)
        states.forEach { (name, state) ->
            shown = state
            rule.mainClock.advanceTimeBy(500)
            assertEquals(name, before, bounds(phones.size + 1))
        }
    }

    @Test @Config(qualifiers = "w1440dp-h810dp-land-mdpi") fun carCardsStay() = nothingMoves(UiProfile.CAR, listOf(iphone, pixel))
    @Test @Config(qualifiers = "w1440dp-h810dp-land-mdpi") fun carCardsStayWithFourPhones() = nothingMoves(UiProfile.CAR, HomeFakes.five.take(4))
    @Test @Config(qualifiers = "w480dp-h810dp-port-mdpi") fun carRowsStayInASplitScreen() = nothingMoves(UiProfile.CAR, listOf(iphone, pixel))
    @Test @Config(qualifiers = "w860dp-h400dp-land-mdpi") fun phoneCardsStay() = nothingMoves(UiProfile.HANDHELD, listOf(iphone, pixel))
    @Test @Config(qualifiers = "w400dp-h860dp-port-mdpi") fun phoneRowsStay() = nothingMoves(UiProfile.HANDHELD, listOf(iphone, pixel))

    @Test @Config(qualifiers = "w1440dp-h810dp-land-mdpi") fun theCardDoesWhatItsButtonSays() {
        val states = states(listOf(iphone, pixel))
        shown = states.getValue("ready")
        rule.setContent { CarLinkTheme(UiProfile.CAR, ThemeMode.DARK) { HomeContent(shown, actions) } }
        // By name: Pixel 8, then Sara's iPhone.
        fun tap(state: String, card: Int) {
            shown = states.getValue(state)
            rule.waitForIdle()
            rule.onNodeWithTag(TAG_CARD + card).performClick()
        }
        tap("ready", 1); tap("permission", 1); tap("permission", 0); tap("connecting", 1); tap("connecting", 0)
        tap("connected", 1); tap("connected", 0); tap("second phone", 0); tap("failed PHONE_DID_NOT_ANSWER", 1); tap("failed PHONE_DID_NOT_ANSWER", 0)
        assertEquals(listOf("connect ${iphone.name}", "allow", "connect ${pixel.name}", "disconnect", "switch ${pixel.name}",
            "open", "switch ${pixel.name}", "accept", "retry", "connect ${pixel.name}"), done)
    }

    @Test @Config(qualifiers = "w1440dp-h810dp-land-mdpi") fun onlyTheLastPhoneAsksForWhatIsMissing() {
        shown = states(listOf(iphone, pixel)).getValue("permission")
        rule.setContent { CarLinkTheme(UiProfile.CAR, ThemeMode.DARK) { HomeContent(shown, actions) } }
        assertEquals(1, rule.onAllNodesWithText("Allow", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        rule.onNodeWithText("Which phone?").assertExists()
    }
}
