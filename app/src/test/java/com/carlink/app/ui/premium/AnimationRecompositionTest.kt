package com.carlink.app.ui.premium

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.test.junit4.createComposeRule
import com.carlink.app.gallery.HomeFakes
import com.carlink.app.ui.home.HomeContent
import com.carlink.app.ui.theme.CarLinkTheme
import com.carlink.app.ui.theme.ThemeMode
import com.carlink.app.ui.theme.UiProfile
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The connecting animation (the phone's logo filling up) redraws without recomposing: its values are read in the draw phase (docs/LOW_END_PERFORMANCE.md, round 2).
 * Reading them in composition would run Home again on every frame.
 */
@OptIn(InternalComposeTracingApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1024dp-h600dp-land-mdpi")
class AnimationRecompositionTest {
    @get:Rule val rule = createComposeRule()

    /** Counts the composable functions that run, by their trace name ("FillingLogo (HomeFlowUi.kt:73)"). */
    private class Counter : CompositionTracer {
        val runs = mutableMapOf<String, Int>()
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
            val name = info.substringBefore(" (").substringAfterLast('.')
            runs[name] = (runs[name] ?: 0) + 1
        }
        override fun traceEventEnd() {}
        override fun isTraceInProgress() = true
    }

    private object Off : CompositionTracer {
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {}
        override fun traceEventEnd() {}
        override fun isTraceInProgress() = false
    }

    @After fun tracerOff() = Composer.setTracer(Off)

    private fun runsDuringOneSecond(lite: Boolean): Map<String, Int> {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CarLinkTheme(UiProfile.CAR, ThemeMode.DARK, liteRendering = lite) {
                with(HomeFakes) { HomeContent(ui(link = connecting(2), phones = listOf(iphone, pixel)), actions) }
            }
        }
        rule.mainClock.advanceTimeBy(200)
        val counter = Counter()
        Composer.setTracer(counter)
        repeat(60) { rule.mainClock.advanceTimeByFrame() }
        Composer.setTracer(Off)
        return counter.runs
    }

    @Test fun fullRenderingAnimatesWithoutRecomposing() {
        val runs = runsDuringOneSecond(lite = false)
        assertTrue("nothing recomposes while the logo fills: $runs", runs.isEmpty())
    }

    @Test fun liteRenderingAnimatesWithoutRecomposing() {
        val runs = runsDuringOneSecond(lite = true)
        assertTrue("nothing recomposes while the logo fills: $runs", runs.isEmpty())
    }
}
