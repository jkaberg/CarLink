package com.carlink.app.entry

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = android.app.Application::class)
class BluetoothPairingTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test fun aBydOpensItsOwnScreenOnly() {
        val started = mutableListOf<Intent>()
        assertTrue(BluetoothPairing.open(app) { started += it })
        assertEquals(listOf("com.byd.btsetting"), started.map { it.component?.packageName })
    }

    @Test fun otherStereosOpenAndroids() {
        val started = mutableListOf<Intent>()
        assertTrue(BluetoothPairing.open(app) { if (it.component != null) throw ActivityNotFoundException() else started += it })
        assertEquals(listOf(Settings.ACTION_BLUETOOTH_SETTINGS), started.map { it.action })
    }

    @Test fun noScreenAtAllIsReported() = assertFalse(BluetoothPairing.open(app) { throw ActivityNotFoundException() })
}
