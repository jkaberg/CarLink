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
