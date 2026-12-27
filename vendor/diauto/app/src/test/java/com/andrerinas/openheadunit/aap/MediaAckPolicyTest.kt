package com.andrerinas.openheadunit.aap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAckPolicyTest {
    // Header flags: 9 first, 11 whole, 8 middle, 10 last (bit 0 first, bit 1 last, bit 3 encrypted).
    @Test fun aFirstOrWholeMessageIsAcked() {
        for (flags in listOf(9, 11)) for (type in listOf(0, 1)) assertTrue("flags $flags type $type", MediaAckPolicy.acks(flags, type))
    }

    @Test fun aContinuationIsNeverAckedWhateverItsFirstBytesSay() {
        for (flags in listOf(8, 10)) for (type in listOf(0, 1)) assertFalse("flags $flags type $type", MediaAckPolicy.acks(flags, type))
    }

    @Test fun otherTypesAreNotMediaData() {
        for (type in listOf(2, 32768, 65535)) assertFalse(MediaAckPolicy.acks(11, type))
    }

    /** A 4-fragment frame whose middle fragments begin with an Annex B start code: still one ack. */
    @Test fun aFragmentedFrameWithZeroRunsInItsMiddleIsAckedOnce() {
        // (flags, first two payload bytes read as the type)
        val fragments = listOf(9 to 0x0000, 8 to 0x0000, 8 to 0x0001, 10 to 0x0000)
        assertEquals(1, fragments.count { (flags, type) -> MediaAckPolicy.acks(flags, type) })
        // Upstream's rule (type only) counted every one of them.
        assertEquals(4, fragments.count { (_, type) -> type == 0 || type == 1 })
    }

    // CarLink: protocol 5.0 and later.
    @Test fun audioTakesNoAcksFromProtocol5AndVideoStillDoes() {
        assertTrue(MediaAckPolicy.ackless(null, 6, audio = true))
        assertFalse(MediaAckPolicy.ackless(null, 6, audio = false))
        for (audio in listOf(true, false)) assertFalse(MediaAckPolicy.ackless(null, 1, audio))
    }

    @Test fun thePhonesOwnFlowControlWins() {
        assertTrue(MediaAckPolicy.ackless(2, 6, audio = false))
        assertFalse(MediaAckPolicy.ackless(1, 6, audio = true))
    }
}
