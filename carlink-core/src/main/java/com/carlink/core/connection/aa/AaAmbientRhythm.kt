package com.carlink.core.connection.aa

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.shilapi.xcertplay.hud.BydCarMusicRhythm
import com.shilapi.xcertplay.media.AmbientMusicBandAnalyzer

/**
 * ":aa" process: the car's ambient-light music rhythm while Android Auto music plays ([com.carlink.core.connection.AmbientRhythm]).
 *
 * The rhythm runs while the phone reports music playing and the session wrote [AaSessionSettings.AMBIENT_RHYTHM_KEY];
 * a change of that key (the driver's switch) applies at once. The media channel's PCM goes through DiPlay's band
 * analyzer, and its 16 bands go to the car about 11 times a second, as DiPlay does for CarPlay. The car drops the
 * rhythm by itself when this process dies.
 */
internal class AaAmbientRhythm(
    private val enabled: () -> Boolean,
    private val setPlaying: (Boolean) -> Unit,
    private val sendBands: (IntArray) -> Unit,
    private val now: () -> Long = SystemClock::uptimeMillis,
    private val analyzer: () -> AmbientMusicBandAnalyzer = { AmbientMusicBandAnalyzer(MEDIA_SAMPLE_RATE, MEDIA_CHANNELS) },
) {
    @Volatile private var phonePlaying = false
    @Volatile private var running = false
    @Volatile private var bands: AmbientMusicBandAnalyzer? = null
    private var lastBandsMillis = 0L

    /** The phone's media playback state (DiAuto's `onPhonePlaying`). */
    fun onPlaying(playing: Boolean) {
        phonePlaying = playing
        update()
    }

    /** The driver's switch changed. */
    fun onSettingChanged() = update()

    fun onSessionEnded() {
        phonePlaying = false
        update()
        bands = null
    }

    /** Media channel PCM (Android Auto's 48 kHz stereo 16-bit), on DiAuto's audio thread. */
    fun onMediaPcm(data: ByteArray, length: Int) {
        if (!running) return
        val analyzer = bands ?: analyzer().also { bands = it }
        val levels = analyzer.analyze(data, 0, length)
        val time = now()
        if (time - lastBandsMillis < BAND_INTERVAL_MILLIS) return
        lastBandsMillis = time
        sendBands(levels)
    }

    @Synchronized private fun update() {
        val next = phonePlaying && enabled()
        if (next == running) return
        running = next
        setPlaying(next)
    }

    companion object {
        // Android Auto's media sink is 48 kHz stereo 16-bit (DiAuto announces it so).
        private const val MEDIA_SAMPLE_RATE = 48_000
        private const val MEDIA_CHANNELS = 2
        // DiPlay's CarPlay feed rate (AmbientMusicController.BAND_INTERVAL_MILLIS).
        internal const val BAND_INTERVAL_MILLIS = 90L

        /** Wires DiPlay's BYD calls; [prefs] are DiAuto's, where the session writes the switch. */
        fun install(app: Context, prefs: SharedPreferences): AaAmbientRhythm {
            val rhythm = AaAmbientRhythm(
                enabled = { prefs.getBoolean(AaSessionSettings.AMBIENT_RHYTHM_KEY, false) },
                setPlaying = { BydCarMusicRhythm.setPlaying(app, it) },
                sendBands = { BydCarMusicRhythm.sendBands(app, it) },
            )
            listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == AaSessionSettings.AMBIENT_RHYTHM_KEY) rhythm.onSettingChanged()
            }.also(prefs::registerOnSharedPreferenceChangeListener)
            return rhythm
        }

        // SharedPreferences keeps its listeners weakly.
        private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    }
}
