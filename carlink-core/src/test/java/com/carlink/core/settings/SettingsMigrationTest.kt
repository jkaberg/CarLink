package com.carlink.core.settings

import com.carlink.core.perf.Perf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsMigrationTest {
    private fun changes(vararg old: Pair<String, String>) = SettingsMigration.changesFrom(old.toMap())

    @Test fun defaultsAreNotChoices() {
        assertEquals(SettingsMigration.Changes(), changes("aa_sw_decode" to "false", "cp_echo" to "false", "aa_playback_focus" to "0",
            "aa_audio_buffer" to "8", "aa_audio_queue" to "50", "aa_sink" to "true", "cp_p2p_channel" to "0", "aa_quick_reconnect" to "false",
            "cp_hevc" to "true", "cp_direct_output" to "true", "aa_codec" to "H.264", "aa_view_mode" to "0"))
    }

    @Test fun aMergedSwitchIsOnIfEitherOldOneWas() {
        for (id in listOf("cp_echo", "cp_voice", "aa_mic_aec", "aa_mic_ns", "aa_mic_agc")) assertEquals(id, true, changes(id to "true").voiceProcessing)
        for (id in listOf("cp_focus", "aa_static_focus")) assertEquals(AudioFocusMode.PHONE, changes(id to "true").focus())
        assertEquals(AudioFocusMode.PHONE, changes("aa_playback_focus" to "2", "aa_static_focus" to "true").audioFocus)
        assertEquals(AudioFocusMode.CAR, changes("aa_playback_focus" to "2").audioFocus)
        assertEquals(WifiDirectBand.GHZ_2_4, changes("cp_p2p_channel" to "-5", "aa_p2p_24" to "true").wifiDirectBand)
        assertEquals(WifiDirectBand.GHZ_5, changes("cp_p2p_channel" to "-5").wifiDirectBand)
        assertEquals(SafePicture.SOFTWARE, changes("aa_sw_decode" to "true").safePicture)
        assertEquals(true, changes("aa_sink" to "false").soundOnPhone)
    }

    private fun SettingsMigration.Changes.focus() = audioFocus

    @Test fun audioTimingMapsToAudioDelay() {
        assertEquals(AudioDelay.LOW, changes("aa_audio_buffer" to "2").audioDelay)
        assertEquals(AudioDelay.LOW, changes("aa_audio_queue" to "10").audioDelay)
        assertEquals(AudioDelay.HIGH, changes("aa_audio_queue" to "0", "aa_audio_buffer" to "8").audioDelay)
        assertNull(changes("aa_audio_queue" to "50").audioDelay)
    }

    @Test fun movedSwitchesBecomeForcedExperiments() {
        assertEquals(setOf(Perf.CP_SMOOTH_VIDEO, Perf.CP_BUFFERED_MUSIC, Perf.AA_LOW_LATENCY_DECODER),
            changes("cp_smooth" to "true", "cp_buffered_music" to "true", "aa_low_latency" to "true").experiments)
    }

    @Test fun mergeKeepsWhatAlreadyMovedOffItsDefault() {
        val now = UnifiedSettings(audioFocus = AudioFocusMode.CAR, audioDelay = AudioDelay.HIGH, safePicture = SafePicture.SOFTWARE)
        val merged = SettingsMigration.merge(now, SettingsMigration.Changes(safePicture = SafePicture.SAFE,
            audioFocus = AudioFocusMode.PHONE, audioDelay = AudioDelay.LOW, voiceProcessing = true))
        assertEquals(AudioFocusMode.CAR, merged.audioFocus)
        assertEquals(AudioDelay.HIGH, merged.audioDelay)
        assertEquals(SafePicture.SOFTWARE, merged.safePicture)
        assertTrue(merged.voiceProcessing)
        assertFalse(SettingsMigration.merge(UnifiedSettings(), SettingsMigration.Changes()).voiceProcessing)
    }

    @Test fun everyRemovedIdIsGoneFromTheAdvancedList() {
        val ids = AdvancedSettings.all.map { it.id }.toSet()
        assertTrue(ids.intersect(SettingsMigration.REMOVED_IDS).isEmpty())
    }

    @Test fun shareCarDataFollowsTheChoiceElseTheApprovedDefault() {
        CarDataSharing.defaultOn = false
        assertFalse(UnifiedSettings().shareBattery)
        CarDataSharing.defaultOn = true
        assertTrue(UnifiedSettings().shareBattery && UnifiedSettings().shareMotion)
        assertFalse(UnifiedSettings(shareCarData = false).shareBattery)
        CarDataSharing.defaultOn = false
    }
}
