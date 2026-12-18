package com.carlink.core.connection.aa

import android.view.KeyEvent
import com.andrerinas.openheadunit.HostIntegration.PhoneCall
import com.andrerinas.openheadunit.HostIntegration.PhoneCall.State
import com.carlink.core.connection.IdleCallButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AaCallKeyPolicyTest {
    private val pending = mutableListOf<() -> Unit>()
    private val pressed = mutableListOf<Int>()
    private var back = 0
    private var assistant = 0
    private var time = 100_000L
    private val policy = AaCallKeyPolicy({ pending += it }, { pressed += it }, { assistant++ }, IdleCallButton({ false }, { time }), { back++ })
        .apply { active = true }
    private fun calls(vararg states: State) = policy.onCalls(states.mapIndexed { i, s -> PhoneCall(s, "n$i", "", 0) })
    private fun settle() { pending.toList().also { pending.clear() }.forEach { it() } }
    private fun answer() { assertTrue(policy.onKey(313, true)); assertTrue(policy.onKey(313, false)) }

    @Test fun `the car answered, so the phone gets no second key`() {
        calls(State.RINGING); answer(); calls(State.ACTIVE); settle()
        assertEquals(emptyList<Int>(), pressed)
        assertEquals(1, back)
    }

    @Test fun `a call still ringing is answered on the phone`() {
        calls(State.RINGING); answer(); settle()
        assertEquals(listOf(KeyEvent.KEYCODE_CALL), pressed)
    }

    @Test fun `hang up only when the car did not`() {
        calls(State.ACTIVE); policy.onHangUp(314); calls(); settle()
        assertEquals(emptyList<Int>(), pressed)
        calls(State.ACTIVE); policy.onHangUp(314); settle()
        assertEquals(listOf(KeyEvent.KEYCODE_ENDCALL), pressed)
    }

    @Test fun `a second call is never dropped with the first`() {
        calls(State.RINGING, State.ACTIVE); policy.onHangUp(314); calls(State.ACTIVE); settle()
        assertEquals(emptyList<Int>(), pressed)
    }

    @Test fun `without a call the answer button opens the assistant, but not right after one`() {
        answer(); settle()
        assertEquals(1, assistant)
        calls(State.ACTIVE); answer(); calls(); answer(); settle()
        assertEquals(1, assistant)
        time += IdleCallButton.AFTER_CALL_MILLIS
        answer(); settle()
        assertEquals(2, assistant)
        assertEquals(emptyList<Int>(), pressed)
    }

    @Test fun `without a session the car keeps its buttons`() {
        calls(State.ACTIVE)
        policy.active = false
        assertFalse(policy.onKey(313, true))
        policy.onHangUp(314); settle()
        assertEquals(emptyList<Int>(), pressed)
    }
}
