package com.carlink.core.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StereoQuirksTest {
    @Test fun matchesATokenInAnyBuildFieldIgnoringCase() {
        assertEquals("qcom-sm6125", StereoQuirks.match(listOf("qti", "TRINKET", null, null))?.id)
        assertEquals("qcom-sm6125", StereoQuirks.match(listOf("QUALCOMM", "trinket", "qcom", null))?.id)
        assertNull(StereoQuirks.match(listOf("Xiaomi", "pipa", "qcom", "SM8250")))
        assertNull(StereoQuirks.match(listOf(null, null, null, null)))
    }

    @Test fun overridesOnlyWhatTheProfileNames() {
        val base = PicturePolicy.ENGINE_DEFAULTS
        val hevcOff = StereoQuirks.Profile("x", listOf("x"), "test", hevc = false).apply(base)
        assertEquals(false, hevcOff.carPlayHevc)
        assertEquals(PicturePolicy.H264, hevcOff.aaCodec)
        assertNull(hevcOff.carPlayDirectVideo)
        val surface = StereoQuirks.PROFILES.first { it.id == "qcom-sm6125" }.apply(base.copy(aaCodec = "H.265", carPlayHevc = true))
        assertEquals(true, surface.aaSurfaceView)
        assertEquals("H.265", surface.aaCodec)
        assertEquals(true, surface.carPlayHevc)
        assertEquals(base.carPlayDirectVideo, surface.carPlayDirectVideo)
    }

    @Test fun everyProfileCitesItsEvidenceAndOverridesSomething() {
        StereoQuirks.PROFILES.forEach { p ->
            assertTrue(p.id, p.evidence.isNotBlank() && p.tokens.isNotEmpty() && p.describe().isNotEmpty())
            assertTrue(p.id, p.tokens.all { it == it.lowercase() })
        }
        assertEquals(StereoQuirks.PROFILES.size, StereoQuirks.PROFILES.map { it.id }.toSet().size)
    }
}
