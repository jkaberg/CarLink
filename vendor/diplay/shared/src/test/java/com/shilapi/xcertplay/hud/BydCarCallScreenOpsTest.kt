package com.shilapi.xcertplay.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** CarLink: hiding BYD's call screen, against a fake `cmd appops`. */
class BydCarCallScreenOpsTest {
    private var mode = "default"
    private var refuses = false
    private val gates = mutableListOf<Boolean>()
    private val ops = BydCarCallScreenOps({ gates += it }) { words ->
        if (words[2] == "set") { if (!refuses) mode = words.last(); "" } else "SYSTEM_ALERT_WINDOW: $mode; time=+1h ago"
    }

    @Test fun `hidden, then put back when the helper ends`() {
        assertEquals("popup=0", ops.handle("hide"))
        assertEquals("ignore", mode)
        assertTrue(ops.hidden)
        ops.end()
        assertEquals("default", mode)
        assertFalse(ops.hidden)
        assertEquals(listOf(true, false), gates)
    }

    @Test fun `the driver's own block is left alone`() {
        mode = "ignore"
        assertEquals("popup=already", ops.handle("hide"))
        ops.end()
        assertEquals("ignore", mode)
    }

    @Test fun `a block left by a killed helper is taken over and put back`() {
        mode = "ignore"
        assertEquals("popup=0", ops.handle("retake"))
        ops.end()
        assertEquals("default", mode)
    }

    @Test fun `a refusal is told`() {
        refuses = true
        assertEquals("popup=ERR", ops.handle("hide"))
        assertFalse(ops.hidden)
    }

    @Test fun `only the fixed requests reach the helper`() {
        assertEquals("popup hide", BydAutoReader.request(BydCarCallScreen.HIDE))
        assertEquals("popup show", BydAutoReader.request(BydCarCallScreen.SHOW))
        assertNull(BydAutoReader.request("carlink popup reboot"))
    }
}
