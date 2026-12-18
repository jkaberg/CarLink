package com.carlink.core.connection.aa

import android.view.KeyEvent
import com.andrerinas.openheadunit.HostIntegration.PhoneCall
import com.andrerinas.openheadunit.HostIntegration.PhoneCall.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AaCallKeyPolicyTest {
    private val pending = mutableListOf<() -> Unit>()
    private val pressed = mutableListOf<Int>()
    private var back = 0
    private val policy = AaCallKeyPolicy({ pending += it }, { pressed += it }, { back++ }).apply { active = true }
    private fun calls(vararg states: State) = policy.onCalls(states.mapIndexed { i, s -> PhoneCall(s, "n$i", "", 0) })
    private fun wait() { pending.toList().also { pending.clear() }.forEach { it() } }
    private fun answer() { assertTrue(policy.onKey(313, true)); assertTrue(policy.onKey(313, false)) }

    @Test fun `the car answered, so the phone gets no second key`() {
        calls(State.RINGING); answer(); calls(State.ACTIVE); wait()
        assertEquals(emptyList<Int>(), pressed)
        assertEquals(1, back)
    }

    @Test fun `a call still ringing is answered on the phone`() {
        calls(State.RINGING); answer(); wait()
        assertEquals(listOf(KeyEvent.KEYCODE_CALL), pressed)
    }

    @Test fun `hang up only when the car did not`() {
        calls(State.ACTIVE); policy.onHangUp(314); calls(); wait()
        assertEquals(emptyList<Int>(), pressed)
        calls(State.ACTIVE); policy.onHangUp(314); wait()
        assertEquals(listOf(KeyEvent.KEYCODE_ENDCALL), pressed)
    }

    @Test fun `a second call is never dropped with the first`() {
        calls(State.RINGING, State.ACTIVE); policy.onHangUp(314); calls(State.ACTIVE); wait()
        assertEquals(emptyList<Int>(), pressed)
    }

    @Test fun `without a call or a session the car keeps its buttons`() {
        assertFalse(policy.onKey(313, true))
        calls(State.ACTIVE)
        policy.active = false
        assertFalse(policy.onKey(313, true))
        policy.onHangUp(314); wait()
        assertEquals(emptyList<Int>(), pressed)
    }
}
