package com.carlink.app.ui.home

/*
 * Home's decisions as pure functions (no strings, no composables), so every state is unit-tested.
 */

/**
 * "Not on your Wi-Fi", made specific: the network this screen is on and the one Same Wi-Fi was set up
 * for, as (joined, saved). Null unless Android gave both names (it hides them without Location) and
 * they differ, so the copy stays generic rather than guessing.
 */
internal fun wifiMismatch(network: com.carlink.app.ui.NetworkPreview?): Pair<String, String>? {
    val joined = network?.joinedSsid?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown ssid>" } ?: return null
    val saved = network.savedSameWifi.trim().takeIf { it.isNotEmpty() } ?: return null
    return if (joined != saved) joined to saved else null
}

/**
 * A failure's actions split between Home's buttons (the filled fix, one quiet alternative, Try again
 * when there is one, and the way back to the phones) and the rest, found behind the cog.
 */
internal fun splitFailureActions(actions: List<FailureAction>): Pair<List<FailureAction>, List<FailureAction>> {
    // Back always ends the buttons, so no failure is a dead end.
    val back = listOfNotNull(FailureAction.DISMISS.takeIf { it in actions })
    val fixes = actions - FailureAction.DISMISS
    val primary = fixes.firstOrNull() ?: return back to listOf(FailureAction.DIAGNOSTICS)
    val secondary = (if (primary != FailureAction.RETRY && FailureAction.RETRY in fixes) FailureAction.RETRY
        else fixes.drop(1).firstOrNull { it != FailureAction.DIAGNOSTICS })
    val hero = listOfNotNull(primary, secondary)
    val panel = (fixes - hero.toSet()).let { if (FailureAction.DIAGNOSTICS in it) it else it + FailureAction.DIAGNOSTICS }
    return hero + back to panel
}
