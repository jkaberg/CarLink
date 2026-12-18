package com.carlink.app.switcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NaviVolumeNoticeTest {
    @Test fun `only a navigation slider of its own at 0 is silent`() {
        assertTrue(NaviVolumeNotice.silent(14) { 0 })
        assertFalse(NaviVolumeNotice.silent(14) { 4 })
        assertFalse(NaviVolumeNotice.silent(android.media.AudioManager.STREAM_MUSIC) { 0 })
        assertFalse(NaviVolumeNotice.silent(Int.MIN_VALUE) { error("not asked") })
    }
}
