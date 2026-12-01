package com.andrerinas.openheadunit.aap

import com.andrerinas.openheadunit.aap.protocol.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test

class SessionExperimentsTest {
    private val on = setOf("aa-aac-media-audio")

    @After fun reset() { SessionExperiments.mediaAac = false }

    @Test fun aacMediaOnlyOnWirelessWithTheExperimentAndNoUserChoice() {
        assertTrue(SessionExperiments.mediaAacWanted(on, wireless = true, userAac = false))
        assertFalse("off", SessionExperiments.mediaAacWanted(emptySet(), wireless = true, userAac = false))
        assertFalse("usb", SessionExperiments.mediaAacWanted(on, wireless = false, userAac = false))
        assertFalse("user already chose AAC for all", SessionExperiments.mediaAacWanted(on, wireless = true, userAac = true))
    }

    @Test fun onlyTheMediaStreamSwitchesCodec() {
        SessionExperiments.mediaAac = true
        assertTrue(SessionExperiments.isAac(Channel.ID_AUD, userAac = false))
        assertFalse(SessionExperiments.isAac(Channel.ID_AU1, userAac = false))
        assertFalse(SessionExperiments.isAac(Channel.ID_AU2, userAac = false))
        SessionExperiments.mediaAac = false
        assertFalse(SessionExperiments.isAac(Channel.ID_AUD, userAac = false))
        assertTrue("the user setting still applies to every stream", SessionExperiments.isAac(Channel.ID_AU1, userAac = true))
    }

    @Test fun videoConfigExtrasFollowTheirKey() {
        assertTrue(SessionExperiments.videoConfigExtras(setOf("aa-video-config-byd")))
        assertEquals(false, SessionExperiments.videoConfigExtras(on))
    }
}
