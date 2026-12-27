package com.andrerinas.openheadunit.aap

import com.andrerinas.openheadunit.HostIntegration
import com.andrerinas.openheadunit.aap.HandshakeMessagePolicy.LEGACY
import com.andrerinas.openheadunit.aap.HandshakeMessagePolicy.MODERN
import com.andrerinas.openheadunit.aap.HandshakeMessagePolicy.VIDEO_APPS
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

    @Test fun `the 1_2 request keeps its bytes and a newer one changes only the version`() {
        assertArrayEquals(Messages.versionRequest, Messages.versionRequest(1, 2))
        assertArrayEquals(byteArrayOf(0, 3, 0, 6, 0, 1, 0, 1, 0, 7), Messages.versionRequest(1, 7))
        assertArrayEquals(byteArrayOf(0, 3, 0, 6, 0, 1, 0, 6, 0, 0), Messages.versionRequest(6, 0))
    }

    @Test fun `each refusal steps down to the next older version`() {
        assertEquals(VIDEO_APPS, HandshakeMessagePolicy.requested(on, videoApps = true, refused = emptySet()))
        assertEquals(MODERN, HandshakeMessagePolicy.requested(on, videoApps = true, refused = setOf(VIDEO_APPS)))
        assertEquals(LEGACY, HandshakeMessagePolicy.requested(on, videoApps = true, refused = setOf(VIDEO_APPS, MODERN)))
        assertEquals(LEGACY, HandshakeMessagePolicy.requested(emptySet(), videoApps = true, refused = setOf(VIDEO_APPS)))
    }

    @Test fun `without video apps 6_0 is never asked for`() {
        assertEquals(MODERN, HandshakeMessagePolicy.requested(on, videoApps = false, refused = emptySet()))
        assertEquals(LEGACY, HandshakeMessagePolicy.requested(on, videoApps = false, refused = setOf(MODERN)))
        assertEquals(LEGACY, HandshakeMessagePolicy.requested(emptySet(), videoApps = false, refused = emptySet()))
    }

    @Test fun `the reply's version and status are read as unsigned big endian`() {
        assertEquals(VersionReply(1, 7, 0), HandshakeMessagePolicy.versionReply(response(0, 1, 0, 7, 0, 0)))
        assertEquals(VersionReply(1, 5, 0xFFFF), HandshakeMessagePolicy.versionReply(response(0, 1, 0, 5, 0xFF, 0xFF)))
        assertNull(HandshakeMessagePolicy.versionReply(response(0, 1, 0, 7)))
        assertNull(HandshakeMessagePolicy.versionReply(byteArrayOf(0, 3, 0, 8, 0, 3, 0, 1, 0, 7, 0, 0)))
    }

    @Test fun `a refusal or an unknown major version is asked again, 1_2 never`() {
        val refused = VersionReply(1, 5, 0xFFFF)
        assertTrue(HandshakeMessagePolicy.asksAgain(MODERN, refused))
        assertTrue(HandshakeMessagePolicy.asksAgain(VIDEO_APPS, refused))
        assertFalse(HandshakeMessagePolicy.asksAgain(LEGACY, refused))
        assertFalse(HandshakeMessagePolicy.asksAgain(MODERN, VersionReply(1, 7, 0)))
        // A lower minor with a match is an answer, and a short reply was always accepted.
        assertFalse(HandshakeMessagePolicy.asksAgain(MODERN, VersionReply(1, 6, 0)))
        assertFalse(HandshakeMessagePolicy.asksAgain(MODERN, null))
        // A phone answers 6.0 with its own newest version; one that stops below 6 cannot serve it.
        assertFalse(HandshakeMessagePolicy.asksAgain(VIDEO_APPS, VersionReply(6, 2, 0)))
        assertTrue(HandshakeMessagePolicy.asksAgain(VIDEO_APPS, VersionReply(5, 1, 0)))
    }
}
