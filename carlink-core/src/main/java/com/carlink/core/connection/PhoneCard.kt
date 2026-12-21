package com.carlink.core.connection

import com.carlink.core.core.PhoneKind

/**
 * One phone on the connecting screen, as Android Auto's window (":aa") draws it: that process has no
 * phone list of its own, so the start command carries the cards ([encode], [decode]).
 */
data class PhoneCard(
    val address: String,
    val name: String,
    val kind: PhoneKind,
    /** The phone that is connecting. */
    val active: Boolean = false,
    /** Called before this one, without an answer ([PhoneSearch.missed]). */
    val missed: Boolean = false,
    /** Not paired: only a cable connects it. */
    val cableOnly: Boolean = false,
) {
    fun encode(): String = listOf(address, kind.name, flag(active), flag(missed), flag(cableOnly), name).joinToString("\t")

    private fun flag(on: Boolean) = if (on) "1" else "0"

    companion object {
        fun decode(line: String): PhoneCard? {
            val f = line.split("\t", limit = 6)
            if (f.size < 6) return null
            val kind = PhoneKind.entries.firstOrNull { it.name == f[1] } ?: return null
            return PhoneCard(f[0], f[5], kind, active = f[2] == "1", missed = f[3] == "1", cableOnly = f[4] == "1")
        }
    }
}
