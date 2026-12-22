package com.andrerinas.openheadunit.aap

import com.andrerinas.openheadunit.HostIntegration

// CarLink: ported from open-headunit 67bcae27 (docs/VENDOR_CHANGES.md).

/** Classifies complete cleartext handshake frames: channel, flags, length (2), type (2), payload. */
internal object HandshakeMessagePolicy {
    /**
     * A VersionResponse (channel 0, type 2). A slow peer answers every version request it was
     * sent, a retried one included, and the extra answers land in the TLS phase, where the
     * SSLEngine would fail on them; the TLS reader skips them.
     */
    fun isLateVersionResponse(frame: ByteArray): Boolean =
        frame.size >= 6 && frame[0] == 0.toByte() && frame[4] == 0.toByte() && frame[5] == 2.toByte()

    /** The peer rejected framing (0xffff) or asked to end this session (ByeByeRequest). */
    fun isTerminalResponse(frame: ByteArray): Boolean = frame.size >= 6 && frame[0] == 0.toByte() &&
        ((frame[4] == (-1).toByte() && frame[5] == (-1).toByte()) ||
            (frame[4] == 0.toByte() && frame[5] == 15.toByte()))

    /**
     * CarLink (open-headunit 68c2bbb5): TCP delivers a request or drops the link, so a resend there
     * reaches the peer only as a duplicate, and after one Android Auto's head unit server stops
     * answering. USB can lose a request, so it keeps its retries.
     */
    fun versionRequests(isUsb: Boolean): Int = if (isUsb) 3 else 1

    /** CarLink: upstream PR #28: what the phone answered; [status] 0 is a match. */
    data class VersionReply(val major: Int, val minor: Int, val status: Int)

    /** The version and status in a VersionResponse, or null when the peer sent a shorter one. */
    fun versionReply(frame: ByteArray): VersionReply? {
        if (!isLateVersionResponse(frame) || frame.size < 12) return null
        fun short(at: Int) = ((frame[at].toInt() and 0xFF) shl 8) or (frame[at + 1].toInt() and 0xFF)
        return VersionReply(short(6), short(8), short(10))
    }

    const val LEGACY_MINOR = 2
    const val MODERN_MINOR = 7

    /**
     * The protocol 1.x minor to ask for: 1.7 with the experiment `aa-gal-1-7`, unless a phone refused
     * it since the engine process started ([refusedBefore]), else DiAuto's 1.2.
     */
    fun requestedMinor(experiments: Set<String>, refusedBefore: Boolean): Int =
        if (HostIntegration.EXPERIMENT_GAL_1_7 in experiments && !refusedBefore) MODERN_MINOR else LEGACY_MINOR

    /** A phone that refuses the newer version is asked once more, for 1.2, on the same connection. */
    fun retriesAsLegacy(requestedMinor: Int, reply: VersionReply?): Boolean =
        requestedMinor != LEGACY_MINOR && reply != null && reply.status != 0
}
