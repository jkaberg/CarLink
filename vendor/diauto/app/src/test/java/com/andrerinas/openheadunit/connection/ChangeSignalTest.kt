package com.andrerinas.openheadunit.connection

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// CarLink: the handshake's event-driven waits.
class ChangeSignalTest {
    @Test fun aChangeBeforeTheWaiterIsNotMissed() = runBlocking {
        val signal = ChangeSignal()
        var ready = false
        ready = true
        signal.changed()
        assertTrue(signal.awaitTrue(5_000) { ready })
    }

    @Test fun aChangeAfterTheWaiterWakesItAtOnce() = runBlocking {
        val signal = ChangeSignal()
        val ready = java.util.concurrent.atomic.AtomicBoolean(false)
        val started = System.nanoTime()
        launch { delay(50); ready.set(true); signal.changed() }
        assertTrue(signal.awaitTrue(5_000) { ready.get() })
        assertTrue("took ${(System.nanoTime() - started) / 1_000_000} ms", (System.nanoTime() - started) / 1_000_000 < 1_000)
    }

    @Test fun noChangeEndsAtTheDeadline() = runBlocking {
        val started = System.nanoTime()
        assertFalse(ChangeSignal().awaitTrue(150) { false })
        assertTrue((System.nanoTime() - started) / 1_000_000 in 100..1_500)
    }

    @Test fun aNewSessionStartsClean() = runBlocking {
        // Nothing is kept between waits: a condition that held for the last session says nothing about this one.
        val signal = ChangeSignal()
        var ready = true
        signal.changed()
        assertTrue(signal.awaitTrue(100) { ready })
        ready = false
        assertFalse(signal.awaitTrue(100) { ready })
    }

    @Test fun inboundMessageWinsAndIsNotLost() = runBlocking {
        val inbound = Channel<Int>(Channel.UNLIMITED)
        inbound.send(7)
        assertEquals(InboundWake.Message(7), awaitInbound(inbound, 1_000))
    }

    @Test fun inboundTimesOutThenStillDeliversTheLateMessage() = runBlocking {
        val inbound = Channel<Int>(Channel.UNLIMITED)
        assertEquals(InboundWake.TimedOut, awaitInbound(inbound, 50))
        inbound.send(9)
        assertEquals(InboundWake.Message(9), awaitInbound(inbound, 50))
    }

    @Test fun aWakeBeforeTheWaitEndsItAtOnce() = runBlocking {
        val inbound = Channel<Int>(Channel.UNLIMITED)
        val wake = Channel<Unit>(Channel.CONFLATED)
        wake.trySend(Unit)
        assertEquals(InboundWake.Woken, awaitInbound(inbound, 5_000, wake))
        assertEquals(InboundWake.TimedOut, awaitInbound(inbound, 50, wake)) // consumed: it does not leak into the next wait
    }

    @Test fun aClosedChannelIsReported() = runBlocking {
        val inbound = Channel<Int>(Channel.UNLIMITED)
        inbound.close()
        assertEquals(InboundWake.Closed, awaitInbound(inbound, 1_000))
    }
}
