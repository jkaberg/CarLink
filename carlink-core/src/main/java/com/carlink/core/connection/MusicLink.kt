package com.carlink.core.connection

import android.content.Context
import com.carlink.core.settings.VehicleProfile

/**
 * Wireless Android Auto's music on a BYD: uncompressed, which spares the car's CPU the decoding, until it
 * keeps breaking up. Then the session restarts with AAC, a tenth of the data, for the rest of the drive. The
 * format is agreed only when the phone connects. Other cars always get AAC, as before.
 */
internal class MusicLink(context: Context, private val now: () -> Long = System::currentTimeMillis) {
    private val prefs = context.applicationContext.getSharedPreferences("carlink_music_link", Context.MODE_PRIVATE)

    /** For a session about to start. */
    fun compressed(profile: VehicleProfile): Boolean {
        if (profile != VehicleProfile.BYD_DILINK) return true
        val since = prefs.getLong(KEY, 0L)
        return since > 0 && now() - since in 0 until DRIVE_MILLIS
    }

    /** The music kept breaking up. True when a restart will change the format. */
    fun brokeUp(profile: VehicleProfile): Boolean {
        if (compressed(profile)) return false
        prefs.edit().putLong(KEY, now()).apply()
        return true
    }

    /** The screen went off: the drive is over. */
    fun driveEnded() { if (prefs.contains(KEY)) prefs.edit().remove(KEY).apply() }

    companion object {
        private const val KEY = "broke_up_at"
        /** When the screen-off was missed (the process was not alive). */
        internal const val DRIVE_MILLIS = 4L * 60 * 60 * 1000
    }
}

/** ":aa": counts the running music stream's underruns in windows and says once when it keeps breaking up. */
internal class MusicWatch {
    private val windows = ArrayDeque<Boolean>()
    private var last = 0
    private var said = false

    /** A new stream counts its underruns from zero. */
    @Synchronized fun streamEnded() { last = 0 }
    @Synchronized fun reset() { windows.clear(); last = 0; said = false }

    /** One window of playing music; [underruns] is the stream's total. True once, on [BAD] bad windows of [OF]. */
    @Synchronized fun window(underruns: Int): Boolean {
        val bad = underruns > last
        last = underruns
        windows.addLast(bad)
        if (windows.size > OF) windows.removeFirst()
        if (said || windows.count { it } < BAD) return false
        said = true
        return true
    }

    companion object { const val BAD = 3; const val OF = 6 }
}
