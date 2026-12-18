package com.andrerinas.openheadunit.connection

// CarLink: new file. Event-driven waits for the wireless handshake (docs/VENDOR_CHANGES.md).

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Something a wait depends on changed." [awaitTrue] returns at once when the condition already
 * holds (a change that came before the waiter is not missed: the condition is read first) and
 * otherwise sleeps until [changed] is called, up to a deadline. Holds no per-session state, only a
 * counter, so nothing from one session reaches the next. Replaces `while (!cond) delay(n)`.
 */
internal class ChangeSignal {
    private val version = MutableStateFlow(0)

    fun changed() = version.update { it + 1 }

    /** True when [condition] held within [timeoutMs]; it is re-read after every [changed]. */
    suspend fun awaitTrue(timeoutMs: Long, condition: () -> Boolean): Boolean =
        withTimeoutOrNull(timeoutMs) { version.first { condition() } } != null
}

internal sealed interface InboundWake<out T> {
    data class Message<T>(val value: T) : InboundWake<T>
    data object Closed : InboundWake<Nothing>
    data object Woken : InboundWake<Nothing>
    data object TimedOut : InboundWake<Nothing>
}

/**
 * Waits for the next inbound message, a wake-up, or the deadline, whichever comes first. A select,
 * not a timeout around `receive()`: nothing is cancelled, so no message can be lost to a timeout
 * that fires as it arrives (the reason the old loop polled `tryReceive()` every 25 ms).
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun <T> awaitInbound(
    inbound: ReceiveChannel<T>,
    budgetMs: Long,
    wake: ReceiveChannel<Unit>? = null,
): InboundWake<T> = select {
    inbound.onReceiveCatching { result ->
        val value = result.getOrNull()
        if (value != null) InboundWake.Message(value) else InboundWake.Closed
    }
    if (wake != null) wake.onReceive { InboundWake.Woken }
    onTimeout(budgetMs) { InboundWake.TimedOut }
}
