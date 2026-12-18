package com.andrerinas.openheadunit.aap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// CarLink: S3, the gain waits for the surface, not the read loop.
class DeferredVideoFocusTest {
    @Test fun surfaceEarlyTheGainGoesWithTheSetup() {
        val focus = DeferredVideoFocus()
        assertTrue(focus.onSetup { true })
        assertFalse(focus.onSurface()) // nothing owed: no second gain
    }

    @Test fun surfaceLateTheGainIsOwedThenPaidOnce() {
        val focus = DeferredVideoFocus()
        assertFalse(focus.onSetup { false })
        assertTrue(focus.onSurface())
        assertFalse(focus.onSurface())
    }

    @Test fun surfaceArrivingBetweenTheCheckAndTheFlagIsNotLost() {
        val focus = DeferredVideoFocus()
        var calls = 0
        // First look: no surface; second look (after the debt is recorded): up.
        assertTrue(focus.onSetup { ++calls > 1 })
        assertFalse(focus.onSurface())
    }

    @Test fun aSurfaceBeforeAnySetupOwesNothing() {
        assertFalse(DeferredVideoFocus().onSurface())
    }

    @Test fun aNewSessionStartsWithNothingOwed() {
        val focus = DeferredVideoFocus()
        focus.onSetup { false }
        focus.reset()
        assertFalse(focus.onSurface())
    }
}
