package com.carlink.core.connection

import android.content.Context
import com.carlink.core.settings.UnifiedSettings
import com.carlink.core.settings.VehicleProfile
import com.shilapi.xcertplay.hud.BydNavigationOutputs
import com.shilapi.xcertplay.hud.BydOutputSettings
import com.shilapi.xcertplay.hud.CarPlayCallCard

/** Where Android Auto's song and calls go; the adapter's view of [DashboardCards]. */
internal interface PhoneCards {
    /** Whether this session shows them, and so asks the phone for its calls. */
    fun wanted(): Boolean
    fun start()
    fun onSong(detail: String?)
    fun onCall(detail: String?)
    /** The connection dropped: nothing plays and nobody calls until the phone is back. */
    fun clear()
    fun stop()
}

/**
 * The playing song and who is calling on a BYD's dashboard. DiPlay writes both cards and reads them from
 * the iPhone itself; for Android Auto ":aa" sends them here. Main process.
 */
internal class DashboardCards(private val context: Context, private val on: () -> Boolean) : PhoneCards {
    override fun wanted() = on()
    override fun start() = BydNavigationOutputs.hostDashboardStart(context)

    override fun onSong(detail: String?) {
        val song = AaDashboardWire.song(detail) ?: return
        BydNavigationOutputs.hostSong(song.title, song.artist, song.playing)
    }

    override fun onCall(detail: String?) = BydNavigationOutputs.hostCall(AaDashboardWire.call(detail)?.let { call ->
        CarPlayCallCard(CarPlayCallCard.Phase.valueOf(call.phase.name), call.name, call.since)
    })

    override fun clear() {
        BydNavigationOutputs.hostSong(null, null, false)
        BydNavigationOutputs.hostCall(null)
    }

    override fun stop() = BydNavigationOutputs.hostDashboardEnd()

    companion object {
        /** Writes DiPlay's two switches when they differ; a running session follows at once. */
        fun apply(context: Context, settings: UnifiedSettings, profile: VehicleProfile) {
            val on = settings.showsDashboardCards(profile)
            if (BydOutputSettings.clusterSong(context) != on) {
                BydOutputSettings.setClusterSong(context, on)
                BydNavigationOutputs.clusterSongChanged(on)
            }
            if (BydOutputSettings.carPlayCalls(context) != on) {
                BydOutputSettings.setCarPlayCalls(context, on)
                BydNavigationOutputs.carPlayCallsChanged(on)
            }
        }
    }
}

/** How ":aa" words the song and the call for the main process: `key=value;…`, values URL-encoded. */
internal object AaDashboardWire {
    data class Song(val title: String, val artist: String, val playing: Boolean)
    enum class Phase { RINGING, ACTIVE }
    /** [since]: wall clock ms when it was answered. */
    data class Call(val phase: Phase, val name: String, val since: Long?)

    fun encode(song: Song): String = "title=${enc(song.title)};artist=${enc(song.artist)};playing=${song.playing}"

    fun song(detail: String?): Song? {
        val d = com.carlink.core.connection.aa.AaProtocol.parseDetail(detail)
        return Song(dec(d["title"] ?: return null), dec(d["artist"].orEmpty()), d["playing"] == "true")
    }

    fun encode(call: Call?): String = call?.let { "phase=${it.phase};name=${enc(it.name)};since=${it.since ?: 0}" }.orEmpty()

    /** Null: no call. */
    fun call(detail: String?): Call? {
        val d = com.carlink.core.connection.aa.AaProtocol.parseDetail(detail)
        val phase = Phase.entries.firstOrNull { it.name == d["phase"] } ?: return null
        return Call(phase, dec(d["name"].orEmpty()), d["since"]?.toLongOrNull()?.takeIf { it > 0 })
    }

    private fun enc(value: String) = java.net.URLEncoder.encode(value, "UTF-8")
    private fun dec(value: String) = runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
