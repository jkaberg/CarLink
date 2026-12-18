package com.shilapi.xcertplay.media

/**
 * CarLink: new file. Window statistics a host app listens to; standalone DiPlay leaves them unset.
 * Both are called once per DiPlay's own 5 s statistics window, never per frame or buffer.
 */
object HostStats {
    /**
     * The main screen's video window: seconds, frames received and shown per second, the p90 of the
     * decoder's queue-to-output time in ms (-1 without samples), late paced frames and recoveries.
     */
    @Volatile
    @JvmStatic
    var onVideoWindow: ((seconds: Double, rxFps: Double, shownFps: Double, decodeP90Ms: Int, late: Int, recoveries: Int) -> Unit)? = null

    /**
     * One audio stream's window: its [AudioChannel] name (CALL for the phone), the AudioTrack underruns
     * counted in it, the window's length in ms and whether the track was playing.
     */
    @Volatile
    @JvmStatic
    var onAudioWindow: ((channel: String, underruns: Int, windowMillis: Long, playing: Boolean) -> Unit)? = null
}
