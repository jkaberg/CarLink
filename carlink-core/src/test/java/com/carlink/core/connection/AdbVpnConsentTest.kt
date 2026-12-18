package com.carlink.core.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** The pre-flight's silent VPN consent over the stereo's adb, with a fake adb call. */
class AdbVpnConsentTest {
    @Test fun adbGrantSkipsTheDialog() {
        var consent = false
        var calls = 0
        val tried = AtomicBoolean(false)
        assertTrue(AdbVpnConsent.ensure({ consent }, tried, 1_000) { calls++; consent = true })
        assertTrue(AdbVpnConsent.ensure({ consent }, tried, 1_000) { calls++ })
        assertEquals(1, calls)
    }

    @Test fun noAdbFallsBackToTheDialogAndIsNotRetried() {
        var calls = 0
        val tried = AtomicBoolean(false)
        assertFalse(AdbVpnConsent.ensure({ false }, tried, 1_000) { calls++; error("connection refused") })
        assertFalse(AdbVpnConsent.ensure({ false }, tried, 1_000) { calls++ })
        assertEquals(1, calls)
    }

    @Test fun alreadyGrantedNeverTouchesAdb() {
        val tried = AtomicBoolean(false)
        assertTrue(AdbVpnConsent.ensure({ true }, tried, 1_000) { error("adb must not be used") })
        assertFalse(tried.get())
    }

    @Test fun aHangingAdbIsWaitedForAtMostTheBudget() {
        val release = CountDownLatch(1)
        val started = System.nanoTime()
        assertFalse(AdbVpnConsent.ensure({ false }, AtomicBoolean(false), 200) { release.await() })
        val waited = (System.nanoTime() - started) / 1_000_000
        release.countDown()
        assertTrue("waited $waited ms", waited in 150..900)
    }

    @Test fun prewarmReturnsAtOnceAndThePreflightFindsTheGrant() {
        var consent = false
        var calls = 0
        val release = CountDownLatch(1)
        val tried = AtomicBoolean(false)
        val running = AtomicReference<Thread?>(null)
        val started = System.nanoTime()
        AdbVpnConsent.prewarm({ consent }, tried, running) { release.await(); calls++; consent = true }
        assertTrue("prewarm blocked", (System.nanoTime() - started) / 1_000_000 < 200)
        release.countDown() // the attempt finishes while the cable is still being enumerated
        assertTrue(AdbVpnConsent.ensure({ consent }, tried, 1_000, running, AtomicBoolean(false)) { calls++ })
        assertEquals(1, calls)
    }

    @Test fun thePreflightJoinsAPrewarmedAttemptOnceOnly() {
        val release = CountDownLatch(1)
        val tried = AtomicBoolean(false)
        val running = AtomicReference<Thread?>(null)
        val joined = AtomicBoolean(false)
        AdbVpnConsent.prewarm({ false }, tried, running) { release.await() }
        assertFalse(AdbVpnConsent.ensure({ false }, tried, 200, running, joined) { })
        val again = System.nanoTime()
        assertFalse(AdbVpnConsent.ensure({ false }, tried, 5_000, running, joined) { })
        release.countDown()
        assertTrue("second call waited", (System.nanoTime() - again) / 1_000_000 < 500)
    }
}
