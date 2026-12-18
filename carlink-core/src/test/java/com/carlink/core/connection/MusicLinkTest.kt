package com.carlink.core.connection

import android.app.Application
import com.carlink.core.settings.VehicleProfile.BYD_DILINK
import com.carlink.core.settings.VehicleProfile.GENERIC
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MusicLinkTest {
    private var now = 1_000_000L
    private fun link() = MusicLink(RuntimeEnvironment.getApplication()) { now }

    @Test fun `music that breaks up is compressed until the drive ends`() {
        assertFalse(link().compressed(BYD_DILINK))
        assertTrue(link().brokeUp(BYD_DILINK))
        assertTrue(link().compressed(BYD_DILINK))
        assertFalse("one restart per drive", link().brokeUp(BYD_DILINK))
        link().driveEnded()
        assertFalse(link().compressed(BYD_DILINK))
    }

    @Test fun `a missed screen-off is made up for`() {
        link().brokeUp(BYD_DILINK)
        now += MusicLink.DRIVE_MILLIS
        assertFalse(link().compressed(BYD_DILINK))
    }

    @Test fun `other cars keep compressed music`() {
        assertTrue(link().compressed(GENERIC))
        assertFalse(link().brokeUp(GENERIC))
    }

    @Test fun `one dropout is not a bad link, three windows in half a minute are, once`() {
        val watch = MusicWatch()
        assertEquals(List(8) { false }, listOf(1, 1, 1, 1, 1, 1, 2, 2).map(watch::window))
        assertEquals(listOf(false, true, false), listOf(3, 4, 5).map(watch::window))
        watch.reset()
        assertEquals(listOf(false, false), listOf(1, 2).map(watch::window))
        watch.streamEnded()
        assertTrue(watch.window(1))
    }
}
