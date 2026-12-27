package com.carlink.byd

import android.content.Context
import android.content.pm.PackageManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BydCarTest {
    private val app: Context = RuntimeEnvironment.getApplication()

    @After fun tearDown() = BydCar.resetForTest()

    @Test fun withoutTheSdkThereIsNoCarData() {
        val lines = mutableListOf<String>()
        BydCar.logSink = { lines += it }
        BydCar.install(app)
        assertNull(BydCar.getInt(BydCar.GEARBOX_DEVICE, BydCar.GEARBOX_MODE))
        assertEquals(BydCar.State.MISSING, BydCar.state)
        assertFalse(BydCar.answers())
        assertNull(BydCar.context())
        assertNull(BydCar.getFloat(1014, 1246777400))
        assertNull(BydCar.setInt(1007, 1, 2))
        assertNull(BydCar.device("instrument.BYDAutoInstrumentDevice"))
        assertNull(BydCar.fid("Statistic.STATISTIC_BATTERY_HEALTHY_INDEX"))
        assertNull(BydCar.deviceType("STATISTIC"))
        assertTrue(lines.isEmpty()) // a car without the SDK is not news for the host's log
    }

    @Test fun beforeInstallNothingIsTried() {
        assertNull(BydCar.getInt(BydCar.GEARBOX_DEVICE, BydCar.GEARBOX_MODE))
        assertEquals(BydCar.State.UNTRIED, BydCar.state)
    }

    @Test fun thePermissionContextGrantsOnlyBydPermissionsAndCannotBeSteppedAround() {
        val wrapped = BydCar.PermissionContext(app)
        assertEquals(PackageManager.PERMISSION_GRANTED, wrapped.checkCallingOrSelfPermission("android.permission.BYDAUTO_INSTRUMENT_COMMON"))
        assertEquals(PackageManager.PERMISSION_GRANTED, wrapped.checkPermission("android.permission.BYDAUTO_BODYWORK_GET", 1, 1))
        assertEquals(PackageManager.PERMISSION_GRANTED, wrapped.checkSelfPermission("android.permission.BYDAUTO_AC_SET"))
        wrapped.enforceCallingOrSelfPermission("android.permission.BYDAUTO_STATISTIC_GET", null) // no throw
        wrapped.enforcePermission("android.permission.BYDAUTO_SPEED_GET", 1, 1, null)
        assertEquals(PackageManager.PERMISSION_DENIED, wrapped.checkCallingOrSelfPermission("android.permission.WRITE_SECURE_SETTINGS"))
        assertSame(wrapped, wrapped.applicationContext)
        assertTrue(BydCar.PermissionContext.byd("android.permission.BYDAUTO_X"))
        assertFalse(BydCar.PermissionContext.byd("com.byd.permission.X"))
        assertFalse(BydCar.PermissionContext.byd(null))
    }
}
