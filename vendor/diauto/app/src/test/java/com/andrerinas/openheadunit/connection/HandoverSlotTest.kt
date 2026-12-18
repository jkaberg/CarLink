package com.andrerinas.openheadunit.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable

/** CarLink: the listener opened ahead of the service is handed over once, or closed. */
class HandoverSlotTest {
    private class Listener : Closeable {
        var closed = 0
        override fun close() { closed++ }
    }

    private val timers = mutableListOf<Runnable>()
    private val slot = HandoverSlot<Listener> { timers += it }

    @Test fun aTakenListenerIsTheTakersAlone() {
        val first = Listener()
        assertTrue(slot.open { first })
        assertSame(first, slot.take())
        assertNull(slot.take())
        timers.single().run()
        slot.close()
        assertEquals(0, first.closed)
    }

    @Test fun anUnusedListenerIsClosedWhenItsTimeIsUp() {
        val first = Listener()
        slot.open { first }
        timers.single().run()
        assertEquals(1, first.closed)
        assertNull(slot.take())
    }

    @Test fun anOldTimerLeavesTheNextListenerOpen() {
        slot.open { Listener() }
        slot.take()
        val second = Listener()
        slot.open { second }
        timers.first().run()
        assertEquals(0, second.closed)
        assertSame(second, slot.take())
    }

    @Test fun aSecondOpenKeepsTheFirst() {
        val first = Listener()
        slot.open { first }
        assertFalse(slot.open { error("already listening") })
        assertSame(first, slot.take())
    }

    @Test fun nothingIsHeldWhenBluetoothGivesNoListener() {
        assertFalse(slot.open { null })
        assertNull(slot.take())
    }
}
