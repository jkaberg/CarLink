package com.shilapi.xcertplay.hud

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** CarLink: only the start made by the wheel's answer button is turned down. */
class BydPhoneAppGateTest {
    private val pkg = "com.byd.bluetoothcall"
    private val screen = "$pkg.BluetoothCallActivity"

    @Test fun `the button's start is refused`() = assertTrue(BydPhoneAppGate.refuses(pkg, screen, null, null))

    @Test fun `the phone app's icon and every other screen open`() {
        assertFalse(BydPhoneAppGate.refuses(pkg, screen, "android.intent.action.MAIN", setOf("android.intent.category.LAUNCHER")))
        assertFalse(BydPhoneAppGate.refuses(pkg, "$pkg.SearchContactsActivity", null, null))
        assertFalse(BydPhoneAppGate.refuses("com.carlink.app", screen, null, null))
    }
}
