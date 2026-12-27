package com.shilapi.xcertplay.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BydParkedStateTest {
    @Test
    fun readsTheGearboxValue() {
        assertEquals(true, BydParkedState.parked(1))
        assertEquals(false, BydParkedState.parked(2))
        assertEquals(false, BydParkedState.parked(4))
        assertEquals(false, BydParkedState.parked(6))
    }

    @Test
    fun unknownGearIsNotParked() {
        assertNull(BydParkedState.parked(null as Int?))
        assertNull(BydParkedState.parked(0))
        assertNull(BydParkedState.parked(-10011))
    }
}
