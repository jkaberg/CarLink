package com.carlink.app.ui.home

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.carlink.app.gallery.HomeFakes.iphone
import com.carlink.app.gallery.HomeFakes.pixel
import com.carlink.app.gallery.HomeFakes.ui
import com.carlink.app.gallery.HomeFakes.unknown
import com.carlink.app.ui.about.AboutContent
import com.carlink.app.ui.about.AboutSheet
import com.carlink.app.ui.about.previewFacts
import com.carlink.app.ui.theme.CarLinkTheme
import com.carlink.app.ui.theme.ThemeMode
import com.carlink.app.ui.theme.UiProfile
import com.carlink.core.core.PhoneKind
import com.carlink.core.detect.PairedPhone
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The sheets over a screen and the questions they ask. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w1440dp-h810dp-land-mdpi")
class SheetsTest {
    @get:Rule val rule = createComposeRule()
    private val done = mutableListOf<String>()
    private val actions = object : HomeActions {
        override fun connect(phone: PairedPhone) { done += "connect ${phone.name} ${phone.kind}" }
        override fun setPhoneKind(phone: PairedPhone, kind: PhoneKind) { done += "kind $kind" }
        override fun forgetPhone(phone: PairedPhone) { done += "forget ${phone.name}" }
    }

    private fun show(content: @Composable () -> Unit) = rule.setContent { CarLinkTheme(UiProfile.CAR, ThemeMode.DARK) { content() } }

    @Test fun aPhoneIsForgottenOnlyAfterTheQuestion() {
        show { PhonesSheet(ui(phones = listOf(iphone, pixel)), actions, onDismiss = { done += "closed" }) }
        rule.onNodeWithContentDescription("Pixel 8", substring = true).performClick()
        assertEquals(emptyList<String>(), done)
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<String>(), done)
        rule.onNodeWithContentDescription("Pixel 8", substring = true).performClick()
        rule.onNodeWithText("Forget").performClick()
        assertEquals(listOf("forget Pixel 8"), done)
    }

    @Test fun anUnknownPhoneIsAskedAboutThenConnected() {
        show { PhonesSheet(ui(phones = listOf(unknown)), actions, onDismiss = { done += "closed" }) }
        rule.onNodeWithText("Galaxy Buds", substring = true).performClick()
        rule.onNodeWithText("Android phone").performClick()
        assertEquals(listOf("kind ANDROID", "connect Galaxy Buds ANDROID", "closed"), done)
    }

    @Test fun repairPicksOneOfSeveralPhones() {
        show { ForgetRepairDialog(listOf(iphone, pixel), iphone, onConfirm = { done += it.name }, onDismiss = {}) }
        rule.onNodeWithText("Sara", substring = true).assertIsSelected()
        rule.onNodeWithText("Pixel 8", substring = true).performClick()
        rule.onNodeWithText("Pixel 8", substring = true).assertIsSelected()
        rule.onNodeWithText("Sara", substring = true).assertIsNotSelected()
    }

    @Test fun aLicenseLeadsBackToTheList() {
        show { AboutContent(previewFacts, initialSheet = AboutSheet.LICENSES) }
        rule.onNodeWithText("GNU Affero General Public License v3").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Components").assertExists()
    }
}
