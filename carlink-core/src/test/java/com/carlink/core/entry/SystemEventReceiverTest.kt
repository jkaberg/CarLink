package com.carlink.core.entry

import android.app.Application
import android.content.Intent
import com.carlink.core.core.PhoneKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Every boot and ignition wake-up the receiver acts on is also in its manifest filter. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class SystemEventReceiverTest {
    @Test fun aSessionStartsInTheBackgroundWhereAndroidAllowsIt() {
        val quiet = SystemEventReceiver.Companion::startsQuietly
        assertTrue(quiet(PhoneKind.ANDROID, 29, true))
        assertTrue(quiet(PhoneKind.IPHONE, 36, true))
        assertFalse("its service needs the app in view", quiet(PhoneKind.ANDROID, 34, true))
        assertFalse("no right to open a screen", quiet(PhoneKind.IPHONE, 29, false))
    }

    @Test fun everyBootActionReachesTheReceiver() {
        val context = RuntimeEnvironment.getApplication()
        assertTrue("com.fyt.boot.ACCON" in SystemEventReceiver.BOOT_ACTIONS)
        for (action in SystemEventReceiver.BOOT_ACTIONS) {
            val receivers = context.packageManager.queryBroadcastReceivers(Intent(action).setPackage(context.packageName), 0)
            assertTrue(action, receivers.any { it.activityInfo.name == SystemEventReceiver::class.java.name })
        }
    }
}
