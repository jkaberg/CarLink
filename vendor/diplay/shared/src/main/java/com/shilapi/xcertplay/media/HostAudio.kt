package com.shilapi.xcertplay.media

/**
 * CarLink: new file. Audio hooks a host app sets; standalone DiPlay leaves them unset and plays and
 * records exactly as upstream.
 */
object HostAudio {
    /**
     * Scales played PCM in place before it is written to the track. The first argument is the
     * stream's own channel (`AudioChannel` name: MEDIA, PHONE, ASSISTANT, NAVIGATION), also when a
     * call plays as media.
     */
    @Volatile
    @JvmStatic
    var playbackPcm: ((channel: String, data: ByteArray, offset: Int, length: Int) -> Unit)? = null

    /** Scales each microphone frame in place before it is encoded and sent to the iPhone. */
    @Volatile
    @JvmStatic
    var microphonePcm: ((data: ByteArray, offset: Int, length: Int) -> Unit)? = null

    /**
     * Legacy stream types by `AudioChannel` name, used where DiPlay's own stream choice is automatic (0).
     * Joying/QZD CarService sorts sources by stream type (CarLink).
     */
    @Volatile
    @JvmStatic
    var legacyStreamTypes: Map<String, Int> = emptyMap()

    /** Lowers CarPlay's own music while the iPhone ducks audio for a navigation prompt (CarLink #83). */
    @Volatile
    @JvmStatic
    var duckMediaForPrompts: Boolean = false

    /**
     * Replaces DiPlay's own call echo canceller (Speex) with the host's (CarLink: Enhanced voice). Asked with the
     * call microphone's frame size in samples and its rate whenever DiPlay would build its canceller; null, or a
     * null answer, keeps DiPlay's own.
     */
    @Volatile
    @JvmStatic
    var callVoiceProcessor: ((frameSamples: Int, sampleRate: Int) -> HostVoiceProcessor?)? = null
}

/** CarLink: a call microphone processor supplied by the host app through [HostAudio.callVoiceProcessor]. */
interface HostVoiceProcessor : java.io.Closeable {
    /**
     * Processes one PCM16LE call microphone [frame] in place, with [reference], what the speaker played over the
     * same window (as DiPlay hands its own canceller). False leaves the frame alone and DiPlay falls back to the
     * platform echo canceller for the rest of the call.
     */
    fun process(frame: ByteArray, reference: ShortArray): Boolean
}

/** Runs a [HostVoiceProcessor] where DiPlay expects its own [CallEchoCanceller]. */
internal class HostCallEchoCanceller(
    private val processor: HostVoiceProcessor,
    override val frameSamples: Int,
) : CallEchoCanceller {
    override fun process(frame: ByteArray, reference: ShortArray): Boolean = processor.process(frame, reference)
    override fun close() = processor.close()
}
