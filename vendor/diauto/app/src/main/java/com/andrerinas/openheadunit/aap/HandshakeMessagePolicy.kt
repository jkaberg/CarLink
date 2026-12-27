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

    /** CarLink: a protocol version to ask the phone for. */
    data class Version(val major: Int, val minor: Int) {
        override fun toString(): String = "$major.$minor"
    }

    val LEGACY = Version(1, 2)
    val MODERN = Version(1, 7)
    /** Android Auto opens its video apps only to a head unit that asked for 6.0 and offers H.265. */
    val VIDEO_APPS = Version(6, 0)

    /**
     * The protocol to ask for: 6.0 when [videoApps], else 1.7 with the experiment `aa-gal-1-7`, else
     * DiAuto's 1.2. One in [refused] (refused since the engine process started) is passed over.
     */
    fun requested(experiments: Set<String>, videoApps: Boolean, refused: Set<Version>): Version =
        listOfNotNull(VIDEO_APPS.takeIf { videoApps }, MODERN.takeIf { HostIntegration.EXPERIMENT_GAL_1_7 in experiments })
            .firstOrNull { it !in refused } ?: LEGACY

    /**
     * Whether the phone must be asked again, for an older version, on the same connection: it refused,
     * or it accepted but does not know the major version asked for.
     */
    fun asksAgain(requested: Version, reply: VersionReply?): Boolean =
        requested != LEGACY && reply != null && (reply.status != 0 || reply.major < requested.major)
}
