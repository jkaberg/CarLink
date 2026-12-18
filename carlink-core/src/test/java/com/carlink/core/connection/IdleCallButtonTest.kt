package com.carlink.core.connection

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleCallButtonTest {
    private var time = 100_000L
    private var carCall = false
    private val button = IdleCallButton({ carCall }, { time })

    @Test fun `opens the assistant without a call`() = assertTrue(button.opensAssistant())

    @Test fun `not while the car has a call, nor right after`() {
        carCall = true
        assertFalse(button.opensAssistant())
        carCall = false
        time += 1_000
        assertFalse(button.opensAssistant())
        time += IdleCallButton.AFTER_CALL_MILLIS
        assertTrue(button.opensAssistant())
    }

    @Test fun `not right after the phone's call`() {
        button.onCall()
        assertFalse(button.opensAssistant())
        time += IdleCallButton.AFTER_CALL_MILLIS
        assertTrue(button.opensAssistant())
    }
}
