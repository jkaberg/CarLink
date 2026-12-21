package com.carlink.core.connection

import com.carlink.core.core.Engine

/**
 * Whose turn it is while an automatic start looks for a phone (pure; unit tested).
 *
 * The last phone is called first. When it stays silent the next known phone is called, and so on, so
 * whoever sits in the car is found without a tap: before, the last phone was called for 24-60 s and
 * no other was ever tried. In turns, because the radio pages one phone at a time; a phone whose
 * Bluetooth connects by itself meanwhile takes over at once ([SessionManager.onBluetoothPhone]).
 *
 * After [ROUNDS] turns each, the first phone gets one last attempt with the whole [StallPlaybook], so
 * a slow phone is never given less time than before.
 */
class PhoneSearch(first: PhoneOption, others: List<PhoneOption>) {
    /** The phones to call, [first] first; the others in the order given (most recently used first). */
    private val phones = (listOf(first) + others).distinctBy { it.address.uppercase() }.take(MAX_PHONES)
    private val turns = mutableMapOf<String, Int>()
    private val silent = linkedSetOf<String>()

    /** No more turns: the phone being called keeps the whole playbook. */
    var last = false
        private set

    /** Phones that took over because their Bluetooth connected; bounded, as a flapping link must not go on for good. */
    var takeovers = 0
        private set

    /** Addresses (upper case) that did not answer their last turn. */
    val missed: Set<String> get() = silent.toSet()

    /** [address] did not answer: the phone to call next, or null to stay with it. [usable] = it can start now. */
    fun next(address: String, usable: (PhoneOption) -> Boolean): PhoneOption? {
        if (last) return null
        val current = address.uppercase()
        turns[current] = (turns[current] ?: 0) + 1
        val candidates = phones.filter { it.address.uppercase() != current && usable(it) }
        val next = candidates.filter { (turns[it.address.uppercase()] ?: 0) < ROUNDS }
            .minByOrNull { turns[it.address.uppercase()] ?: 0 }
            // Everyone had their turns: back to the first phone, for good.
            ?: candidates.firstOrNull { it === phones.first() }.also { last = true }
            ?: return null
        silent += current
        silent -= next.address.uppercase()
        return next
    }

    /** [address]'s Bluetooth connected while the phone being called is silent: whether it may take over. */
    fun takeOver(address: String): Boolean {
        if (takeovers >= MAX_TAKEOVERS) return false
        takeovers++
        silent -= address.uppercase()
        return true
    }

    /** The same search from the start ("Try again"). */
    fun again() = PhoneSearch(phones.first(), phones.drop(1))

    companion object {
        const val ROUNDS = 2
        const val MAX_PHONES = 3
        const val MAX_TAKEOVERS = 4

        /**
         * How long a phone is called before the next one's turn. An iPhone that is away ends its page
         * after 6.4-6.7 s ([BluetoothWarmup.PAGE_WINDOW_MILLIS]). Android Auto's service has to start before it calls.
         */
        private const val CARPLAY_TURN_MILLIS = 7_000L
        private const val ANDROID_AUTO_TURN_MILLIS = 10_000L
        private const val MAX_TURN_MILLIS = 12_000L

        /** [usual]: this phone's median time to answer, when known; a slow phone gets half as much again. */
        fun turnMillis(engine: Engine, usual: Long?): Long {
            val base = if (engine == Engine.CARPLAY) CARPLAY_TURN_MILLIS else ANDROID_AUTO_TURN_MILLIS
            return maxOf(base, minOf((usual ?: 0) * 3 / 2, MAX_TURN_MILLIS))
        }
    }
}
