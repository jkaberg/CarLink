package com.carlink.core.connection

import com.carlink.core.connection.aa.AaSessionSettings
import com.carlink.core.core.Transport
import com.carlink.core.settings.UnifiedSettings
import com.carlink.core.settings.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Show the car's AC bar" in both engines. */
class BottomBarTest {
    private fun aa(settings: UnifiedSettings, profile: VehicleProfile, saved: Int = 1) =
        AaSessionSettings.values(settings, Transport.USB, null, profile, "CarLink", 240, savedScreenMode = saved).values["fullscreen-mode"]

    private fun hiddenInCarPlay(settings: UnifiedSettings, profile: VehicleProfile) =
        CarPlaySettingsPolicy.map(settings, null, profile, false).hideBottomBar

    @Test fun onForAByd_andOthersKeepTheirOwnChoice() {
        assertEquals(2, aa(UnifiedSettings(), VehicleProfile.BYD_DILINK))
        assertEquals(false, hiddenInCarPlay(UnifiedSettings(), VehicleProfile.BYD_DILINK))
        assertNull(aa(UnifiedSettings(), VehicleProfile.GENERIC))
        assertNull(hiddenInCarPlay(UnifiedSettings(), VehicleProfile.GENERIC))
    }

    @Test fun theDriversChoiceWins() {
        val off = UnifiedSettings(keepBottomBar = false)
        assertEquals(1, aa(off, VehicleProfile.BYD_DILINK, saved = 2))
        assertEquals(true, hiddenInCarPlay(off, VehicleProfile.BYD_DILINK))
        assertEquals(2, aa(UnifiedSettings(keepBottomBar = true), VehicleProfile.GENERIC))
    }

    @Test fun theTopOfTheScreenStaysAsChosen() {
        assertEquals("both bars", 0, AaSessionSettings.screenMode(keepBottomBar = true, saved = 0))
        assertEquals("avoid the notch", 3, AaSessionSettings.screenMode(keepBottomBar = false, saved = 3))
    }
}
