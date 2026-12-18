package com.carlink.app.entry

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BydBackgroundStartTest {
    @Test fun `the reminder comes once per install`() {
        assertTrue(BydBackgroundStart.due(openedFor = 0, installedAt = 100))
        assertFalse(BydBackgroundStart.due(openedFor = 100, installedAt = 100))
        assertTrue(BydBackgroundStart.due(openedFor = 100, installedAt = 200))
        assertFalse("an unreadable install time asks nothing", BydBackgroundStart.due(openedFor = 0, installedAt = 0))
    }
}
