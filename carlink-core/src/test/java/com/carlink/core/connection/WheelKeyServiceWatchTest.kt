package com.carlink.core.connection

import android.app.Application
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class WheelKeyServiceWatchTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private var byd = true
    private var restores = 0
    private val watch = WheelKeyServiceWatch({ byd }, { restores++ }, {})

    private fun send(action: String) {
        app.sendBroadcast(Intent(action))
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Test fun theIgnitionAndTheScreenEachBringTheServiceBack() {
        watch.listen(app)
        send("com.byd.action.ACC_ON")
        assertEquals(1, restores)
        send(Intent.ACTION_SCREEN_ON)
        assertEquals("the ignition signal is not the only way", 2, restores)
    }

    @Test fun nothingHappensOffAByd() {
        byd = false
        watch.listen(app)
        send(Intent.ACTION_SCREEN_ON)
        watch.check("connected")
        assertEquals(0, restores)
    }
}
