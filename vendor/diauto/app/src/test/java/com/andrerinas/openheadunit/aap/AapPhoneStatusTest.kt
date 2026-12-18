package com.andrerinas.openheadunit.aap

import com.andrerinas.openheadunit.aap.protocol.Channel
import com.andrerinas.openheadunit.aap.protocol.proto.Control
import com.google.protobuf.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** CarLink: the phone status channel, whole and in fragments. */
class AapPhoneStatusTest {
    private val seen = mutableListOf<String>()
    private val reader = AapPhoneStatus { calls -> seen += calls.joinToString { "${it.state} ${it.name}" } }
    private val status = Control.Service.PhoneStatusService.newBuilder().addCalls(
        Control.Service.PhoneStatus_Call.newBuilder().setState(Control.Service.PhoneStatus_State.HangingUp).setCallerId("Ola")).addCalls(
        Control.Service.PhoneStatus_Call.newBuilder().setState(Control.Service.PhoneStatus_State.Incoming).setCallerId("Kari")
            .setThumbnail(ByteString.copyFrom(ByteArray(300) { it.toByte() }))).build()

    /** [typed]: the two type bytes are in front, as the engine's reader leaves them. */
    private fun message(flags: Int, payload: ByteArray, type: Int, typed: Boolean): AapMessage {
        val data = if (typed) byteArrayOf((type shr 8).toByte(), type.toByte()) + payload else payload
        return AapMessage(Channel.ID_PHONE, flags.toByte(), type, if (typed) 2 else 0, data.size, data + ByteArray(9))
    }

    @Test fun `one message`() {
        assertTrue(reader.process(message(0x0b, status.toByteArray(), 32769, true)))
        assertEquals(listOf("RINGING Kari"), seen)
    }

    @Test fun `fragments are put together`() {
        val bytes = status.toByteArray()
        reader.process(message(0x09, bytes.copyOfRange(0, 100), 32769, true))
        reader.process(message(0x08, bytes.copyOfRange(100, 200), 7, false))
        assertTrue(seen.isEmpty())
        reader.process(message(0x0a, bytes.copyOfRange(200, bytes.size), 7, false))
        assertEquals(listOf("RINGING Kari"), seen)
    }

    @Test fun `the channel's open request is left to the engine`() {
        assertFalse(reader.process(message(0x0f, byteArrayOf(8, 0, 16, 12), 7, true)))
        assertTrue(seen.isEmpty())
    }
}
