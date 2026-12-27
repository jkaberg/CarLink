package com.carlink.core.connection

import com.carlink.core.connection.aa.AaSessionSettings
import com.carlink.core.core.Transport
import com.carlink.core.settings.UnifiedSettings
import org.junit.Assert.assertEquals
import org.junit.Test

/** "Show the car's AC bar" in both engines. */
class BottomBarTest {
    private fun aa(settings: UnifiedSettings, saved: Int = 1) =
        AaSessionSettings.values(settings, Transport.USB, null, "CarLink", 240, savedScreenMode = saved).values["fullscreen-mode"]

    private fun hiddenInCarPlay(settings: UnifiedSettings) = CarPlaySettingsPolicy.map(settings, null, false).hideBottomBar

    @Test fun onByDefault() {
        assertEquals(2, aa(UnifiedSettings()))
        assertEquals(false, hiddenInCarPlay(UnifiedSettings()))
    }

    @Test fun theDriversChoiceWins() {
        val off = UnifiedSettings(keepBottomBar = false)
        assertEquals(1, aa(off, saved = 2))
        assertEquals(true, hiddenInCarPlay(off))
        assertEquals(2, aa(UnifiedSettings(keepBottomBar = true)))
    }

    @Test fun theTopOfTheScreenStaysAsChosen() {
        assertEquals("both bars", 0, AaSessionSettings.screenMode(keepBottomBar = true, saved = 0))
        assertEquals("avoid the notch", 3, AaSessionSettings.screenMode(keepBottomBar = false, saved = 3))
    }
}
