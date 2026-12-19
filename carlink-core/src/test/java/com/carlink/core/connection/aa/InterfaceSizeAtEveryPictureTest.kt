package com.carlink.core.connection.aa

import android.app.Application
import android.content.Context
import com.andrerinas.openheadunit.HostIntegration
import com.andrerinas.openheadunit.utils.HeadUnitScreenConfig
import com.andrerinas.openheadunit.utils.Settings
import com.carlink.core.settings.InterfaceSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Every interface size at every picture quality: Android Auto gets the same canvas in dp (so the same size of everything),
 * and the part it draws in fills the window exactly. Picture Balanced once drew 1.5x too large and cut off (2026-12-19).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [32], manifest = Config.NONE)
class InterfaceSizeAtEveryPictureTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @After fun standalone() { HeadUnitScreenConfig.endSession(); HostIntegration.automaticDensityDpi = null }

    /** The dp canvas of a session, after checking that its visible part covers the [w] x [h] window undistorted. */
    private fun canvas(w: Int, h: Int, resolution: Int, size: InterfaceSize): Pair<Float, Float> {
        HostIntegration.automaticDensityDpi = { dpi, vw, vh ->
            AaSessionSettings.automaticDensityDpi(dpi, vw, vh, sizePercent = AaSessionSettings.sizePercent(size))
        }
        val config = HeadUnitScreenConfig
        config.endSession()
        config.unlockResolution()
        config.init(context, context.resources.displayMetrics, Settings(context).apply {
            resolutionId = resolution
            fullscreenMode = Settings.FullscreenMode.IMMERSIVE
        })
        config.updateSurfaceDimensions(w, h)
        config.beginSession()
        val case = "${w}x$h resolution $resolution $size: ${config.negotiatedResolutionType}"
        val visibleW = config.getNegotiatedWidth() - config.getWidthMargin()
        val visibleH = config.getNegotiatedHeight() - config.getHeightMargin()
        // The video fills the window's view, scaled by getScaleX/Y around its middle: the visible part on screen, in px.
        assertEquals("$case width", w.toFloat(), visibleW * config.getScaleX() * w / config.getNegotiatedWidth(), 3f)
        assertEquals("$case height", h.toFloat(), visibleH * config.getScaleY() * h / config.getNegotiatedHeight(), 3f)
        val dpi = config.getDensityDpi()
        println("$case visible ${visibleW}x$visibleH dpi $dpi = ${visibleW * 160 / dpi}x${visibleH * 160 / dpi} dp")
        return visibleW * 160f / dpi to visibleH * 160f / dpi
    }

    private fun sameAtEveryPicture(w: Int, h: Int) {
        for (size in listOf(InterfaceSize.SMALL, InterfaceSize.MEDIUM, InterfaceSize.LARGE, InterfaceSize.EXTRA_LARGE)) {
            val (fullW, fullH) = canvas(w, h, 0, size)
            for (resolution in 1..3) {
                val (dpW, dpH) = canvas(w, h, resolution, size)
                assertEquals("${w}x$h $size resolution $resolution width", fullW, dpW, fullW * 0.02f)
                assertEquals("${w}x$h $size resolution $resolution height", fullH, dpH, fullH * 0.02f)
                if (w > h) assertTrue("${w}x$h $size resolution $resolution: $dpW x $dpH", dpW >= 747f && dpH >= 449f)
            }
        }
    }

    @Config(qualifiers = "w1280dp-h720dp-land-hdpi")
    @Test fun bydLandscape() { sameAtEveryPicture(1920, 990); sameAtEveryPicture(1920, 1080) }

    @Config(qualifiers = "w1280dp-h720dp-land-hdpi")
    @Test fun bydSplitScreen() { sameAtEveryPicture(950, 990); sameAtEveryPicture(1270, 990); sameAtEveryPicture(630, 990) }

    @Config(qualifiers = "w720dp-h1280dp-port-hdpi")
    @Test fun bydPortrait() { sameAtEveryPicture(1080, 1830); sameAtEveryPicture(1080, 1920) }

    @Config(qualifiers = "w1024dp-h600dp-land-mdpi")
    @Test fun cheapHeadUnit() = sameAtEveryPicture(1024, 600)

    @Config(qualifiers = "w1280dp-h720dp-land-mdpi")
    @Test fun smallPanel() = sameAtEveryPicture(1280, 720)

    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    @Test fun tallPanel() = sameAtEveryPicture(1280, 800)

    @Config(qualifiers = "w1280dp-h480dp-land-hdpi")
    @Test fun ultrawide() = sameAtEveryPicture(1920, 720)

    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun largePanel() = sameAtEveryPicture(2560, 1600)
}
