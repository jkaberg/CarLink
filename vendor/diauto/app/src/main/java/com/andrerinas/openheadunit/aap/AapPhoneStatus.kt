package com.andrerinas.openheadunit.aap

import com.andrerinas.openheadunit.HostIntegration
import com.andrerinas.openheadunit.aap.protocol.proto.Control
import com.andrerinas.openheadunit.utils.AppLog
import java.io.ByteArrayOutputStream

/**
 * CarLink: the phone status channel. The phone sends all its calls at once, with the caller's picture,
 * so a message can come in fragments. Never logs a name or a number.
 */
internal class AapPhoneStatus(
    private val onCalls: (List<HostIntegration.PhoneCall>) -> Unit = { HostIntegration.onPhoneCalls?.invoke(it) },
) {
    private var parts: ByteArrayOutputStream? = null

    /** True when the message was the phone status channel's own; its control messages are left to the engine. */
    fun process(message: AapMessage): Boolean {
        val flags = message.flags.toInt()
        val first = flags and FIRST != 0
        val last = flags and LAST != 0
        if (!first) {
            // A continuation carries no type of its own.
            val open = parts ?: return true
            if (open.size() + message.size > MAX_BYTES) { parts = null; return true }
            open.write(message.data, 0, message.size)
            if (last) { parts = null; parse(open.toByteArray()) }
            return true
        }
        parts = null
        if (message.type < FIRST_PAYLOAD_TYPE) return false
        if (message.type != PHONE_STATUS) return true
        val payload = message.data.copyOfRange(message.dataOffset, message.size)
        if (last) parse(payload) else parts = ByteArrayOutputStream().apply { write(payload) }
        return true
    }

    private fun parse(bytes: ByteArray) {
        try {
            onCalls(Control.Service.PhoneStatusService.parseFrom(bytes).callsList.mapNotNull(::call))
        } catch (e: Exception) {
            AppLog.w("AapPhoneStatus: unreadable phone status (${e.javaClass.simpleName})")
        }
    }

    /** Null: a call that is over, or of a state we do not know. */
    private fun call(call: Control.Service.PhoneStatus_Call): HostIntegration.PhoneCall? {
        if (!call.hasState()) return null
        val state = when (call.state) {
            Control.Service.PhoneStatus_State.Incoming -> HostIntegration.PhoneCall.State.RINGING
            Control.Service.PhoneStatus_State.InCall, Control.Service.PhoneStatus_State.Muted,
            Control.Service.PhoneStatus_State.Conferenced -> HostIntegration.PhoneCall.State.ACTIVE
            Control.Service.PhoneStatus_State.OnHold -> HostIntegration.PhoneCall.State.HELD
            else -> return null
        }
        return HostIntegration.PhoneCall(state, call.callerId.trim(), call.callerNumber.trim(), call.callDurationSeconds.toLong().coerceAtLeast(0))
    }

    private companion object {
        const val FIRST = 0x01
        const val LAST = 0x02
        const val FIRST_PAYLOAD_TYPE = 32768
        const val PHONE_STATUS = 32769
        const val MAX_BYTES = 1024 * 1024
    }
}
