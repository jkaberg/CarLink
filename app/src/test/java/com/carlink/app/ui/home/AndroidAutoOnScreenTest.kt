package com.carlink.app.ui.home

import com.carlink.app.gallery.HomeFakes
import com.carlink.app.ui.offersAndroidAutoOnScreen
import org.junit.Assert.assertEquals
import org.junit.Test

/** Home offers "Run Android Auto on this screen" only with the switch on, and Android Auto installed. */
class AndroidAutoOnScreenTest {
    @Test fun offeredOnlyWhenSwitchedOnAndInstalled() {
        val on = HomeFakes.prefs.copy(androidAutoOnScreen = true, androidAutoInstalled = true, androidAutoCanRunCar = true)
        assertEquals(true, on.offersAndroidAutoOnScreen)
        assertEquals(false, on.copy(androidAutoOnScreen = false).offersAndroidAutoOnScreen)
        assertEquals(false, on.copy(androidAutoInstalled = false).offersAndroidAutoOnScreen)
        // Installed but Google switched its car mode off here (a Samsung tablet): no button that can only fail.
        assertEquals(false, on.copy(androidAutoCanRunCar = false).offersAndroidAutoOnScreen)
    }
}
