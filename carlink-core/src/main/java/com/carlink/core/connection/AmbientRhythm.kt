package com.carlink.core.connection

import android.content.Context
import android.os.Bundle
import com.carlink.core.connection.aa.AaSessionSettings
import com.carlink.core.engine.AndroidAutoSettings
import com.shilapi.xcertplay.media.AmbientMusicSettings

/**
 * BYD: "Ambient light follows the music", one switch for both engines (off by default).
 *
 * The car runs its own music rhythm (the colours and effects of its ambient-light menu, whose Music rhythm switch
 * must be on) for as long as one app holds BYD's `startAudioOutput` call on its audio service. DiPlay's
 * `BydCarMusicRhythm` makes that call from the app's own process and sends the played music's 16 bands to the lamp
 * controller through BYD's SDK (`:byd-sdk`), for head units that make no spectrum of their own for a projected app
 * (a 2023 Han stays dark without them). No ADB is used. CarPlay drives it through DiPlay's own ambient settings
 * ([applyCarPlay]); Android Auto through [com.carlink.core.connection.aa.AaAmbientRhythm] in ":aa". DiPlay's
 * other lamp mode, which sets the lamps itself, stays off: CarLink never turns it on.
 */
object AmbientRhythm {
    /** DiPlay's car rhythm and its band feed follow [on]; written only when they differ (DiPlay commits each save). */
    fun applyCarPlay(context: Context, on: Boolean) {
        val current = AmbientMusicSettings.load(context)
        if (current.carRhythm == on && current.carRhythmFeed == on) return
        AmbientMusicSettings.save(context, current.copy(carRhythm = on, carRhythmFeed = on))
    }

    /** The driver changed the switch: both engines take it at once, a running session included. Off the main thread. */
    fun applyLive(context: Context, on: Boolean) {
        applyCarPlay(context, on)
        AndroidAutoSettings.write(context, Bundle().apply { putBoolean(AaSessionSettings.AMBIENT_RHYTHM_KEY, on) })
    }
}
