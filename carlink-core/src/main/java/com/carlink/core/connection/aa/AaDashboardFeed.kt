package com.carlink.core.connection.aa

import com.andrerinas.openheadunit.HostIntegration.PhoneCall
import com.carlink.core.connection.AaDashboardWire
import com.carlink.core.connection.AaDashboardWire.Call
import com.carlink.core.connection.AaDashboardWire.Phase

/**
 * ":aa": the phone's song and calls for the car's dashboard, sent to the main process only when they
 * change (the phone repeats both every second). The engine's reader thread calls it.
 */
internal class AaDashboardFeed(
    private val send: (kind: String, detail: String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Off: the play state alone (which resume music needs anyway) sends nothing. */
    @Volatile var enabled = false
    private var title = ""
    private var artist = ""
    private var playing = false
    private var sentSong: String? = null
    private var call: Call? = null

    @Synchronized
    fun onSong(title: String, artist: String) {
        this.title = title
        this.artist = artist
        sendSong()
    }

    @Synchronized
    fun onPlaying(playing: Boolean) {
        this.playing = playing
        if (enabled && title.isNotBlank()) sendSong()
    }

    @Synchronized
    fun onCalls(calls: List<PhoneCall>) {
        val next = pick(calls)
        // The same answered call keeps its first start: the phone's whole seconds would make it jitter.
        val kept = call
        val steady = if (next != null && kept != null && next.phase == kept.phase && next.name == kept.name) kept else next
        if (steady == call) return
        call = steady
        send(AaProtocol.KIND_CALL, AaDashboardWire.encode(steady))
    }

    /** A session ended: the next one starts from nothing. */
    @Synchronized
    fun reset() {
        title = ""
        artist = ""
        playing = false
        sentSong = null
        call = null
    }

    private fun sendSong() {
        val detail = AaDashboardWire.encode(AaDashboardWire.Song(title, artist, playing))
        if (detail == sentSong) return
        sentSong = detail
        send(AaProtocol.KIND_SONG, detail)
    }

    /** A ringing call first (call waiting), then the one in progress, then one on hold. */
    private fun pick(calls: List<PhoneCall>): Call? {
        fun first(state: PhoneCall.State) = calls.firstOrNull { it.state == state }
        val shown = first(PhoneCall.State.RINGING) ?: first(PhoneCall.State.ACTIVE) ?: first(PhoneCall.State.HELD) ?: return null
        val name = shown.name.ifEmpty { shown.number }
        return if (shown.state == PhoneCall.State.RINGING) Call(Phase.RINGING, name, null)
        else Call(Phase.ACTIVE, name, now() - shown.seconds * 1000)
    }
}
