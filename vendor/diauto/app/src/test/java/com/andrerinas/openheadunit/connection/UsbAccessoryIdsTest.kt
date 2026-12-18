package com.andrerinas.openheadunit.connection

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// CarLink: a device already in accessory mode is not switched again.
class UsbAccessoryIdsTest {
    @Test fun accessoryIdsAreRecognised() {
        for (pid in 0x2D00..0x2D05) assertTrue(UsbAccessoryMode.isAccessoryIds(0x18D1, pid))
    }

    @Test fun otherDevicesAreSwitched() {
        assertFalse(UsbAccessoryMode.isAccessoryIds(0x18D1, 0x4EE1)) // a phone in MTP
        assertFalse(UsbAccessoryMode.isAccessoryIds(0x04E8, 0x2D00))
        assertFalse(UsbAccessoryMode.isAccessoryIds(0x18D1, 0x2D06))
    }
}
