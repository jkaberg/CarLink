package com.carlink.app.switcher

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.widget.Toast
import com.carlink.app.R
import com.carlink.core.connection.Connection
import com.carlink.core.settings.UnifiedSettingsStore

/** A BYD's navigation slider can stand at 0, and directions would then be missing without a word: said once per app start. */
internal object NaviVolumeNotice {
    private var done = false

    /** A phone's picture came to the front. Main thread. */
    fun onProjection(context: Context) {
        if (done) return
        done = true
        runCatching {
            if (!UnifiedSettingsStore(context).load().usesNaviVolume(Connection.vehicleProfile(context))) return
            val audio = context.getSystemService(AudioManager::class.java) ?: return
            val stream = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).build().volumeControlStream
            if (silent(stream, audio::getStreamVolume)) Toast.makeText(context, R.string.carlink_notice_navi_volume_zero, Toast.LENGTH_LONG).show()
        }
    }

    /** Only a slider of its own: directions that share the music's follow a volume the driver hears. */
    internal fun silent(stream: Int, volume: (Int) -> Int): Boolean =
        stream > 0 && stream != AudioManager.STREAM_MUSIC && volume(stream) == 0
}
