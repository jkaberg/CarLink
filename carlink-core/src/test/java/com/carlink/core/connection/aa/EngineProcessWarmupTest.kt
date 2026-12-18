package com.carlink.core.connection.aa

import org.junit.Assert.assertEquals
import org.junit.Test

class EngineProcessWarmupTest {
    @Test fun warmupIsHandedOffOnceAndNotRunInline() {
        // start() asks its runner for the work and does not run it itself; a second start is a no-op.
        var handed = 0
        EngineProcessWarmup.start { handed++ }
        EngineProcessWarmup.start { handed++ }
        assertEquals(1, handed)
    }
}
