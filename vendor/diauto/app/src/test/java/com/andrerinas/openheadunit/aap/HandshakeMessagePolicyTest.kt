package com.andrerinas.openheadunit.aap

import com.andrerinas.openheadunit.HostIntegration
import com.andrerinas.openheadunit.aap.HandshakeMessagePolicy.VersionReply
import com.andrerinas.openheadunit.aap.protocol.messages.Messages
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** CarLink: the protocol version asked for, and what a phone's answer changes (upstream PR #28). */
class HandshakeMessagePolicyTest {
    private val on = setOf(HostIntegration.EXPERIMENT_GAL_1_7)

    private fun response(vararg payload: Int): ByteArray =
        byteArrayOf(0, 3, 0, (payload.size + 2).toByte(), 0, 2) + payload.map { it.toByte() }.toByteArray()

    @Test fun `the 1_2 request keeps its bytes and 1_7 changes only the minor`() {
        assertArrayEquals(Messages.versionRequest, Messages.versionRequest(2))
        assertArrayEquals(byteArrayOf(0, 3, 0, 6, 0, 1, 0, 1, 0, 7), Messages.versionRequest(7))
    }

    @Test fun `1_7 is asked for only with the experiment and until a phone refuses it`() {
        assertEquals(7, HandshakeMessagePolicy.requestedMinor(on, refusedBefore = false))
        assertEquals(2, HandshakeMessagePolicy.requestedMinor(on, refusedBefore = true))
        assertEquals(2, HandshakeMessagePolicy.requestedMinor(emptySet(), refusedBefore = false))
    }

    @Test fun `the reply's version and status are read as unsigned big endian`() {
        assertEquals(VersionReply(1, 7, 0), HandshakeMessagePolicy.versionReply(response(0, 1, 0, 7, 0, 0)))
        assertEquals(VersionReply(1, 5, 0xFFFF), HandshakeMessagePolicy.versionReply(response(0, 1, 0, 5, 0xFF, 0xFF)))
        assertNull(HandshakeMessagePolicy.versionReply(response(0, 1, 0, 7)))
        assertNull(HandshakeMessagePolicy.versionReply(byteArrayOf(0, 3, 0, 8, 0, 3, 0, 1, 0, 7, 0, 0)))
    }

    @Test fun `only a refused 1_7 is asked again, and never twice`() {
        val refused = VersionReply(1, 5, 0xFFFF)
        assertTrue(HandshakeMessagePolicy.retriesAsLegacy(7, refused))
        assertFalse(HandshakeMessagePolicy.retriesAsLegacy(2, refused))
        assertFalse(HandshakeMessagePolicy.retriesAsLegacy(7, VersionReply(1, 7, 0)))
        // A lower version with a match is an answer, and a short reply was always accepted.
        assertFalse(HandshakeMessagePolicy.retriesAsLegacy(7, VersionReply(1, 6, 0)))
        assertFalse(HandshakeMessagePolicy.retriesAsLegacy(7, null))
    }
}
