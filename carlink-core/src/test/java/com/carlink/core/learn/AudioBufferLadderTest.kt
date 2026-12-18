package com.carlink.core.learn

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioBufferLadderTest {
    private val aa = AudioBufferLadder.ANDROID_AUTO
    private val cp = AudioBufferLadder.CARPLAY

    @Test fun androidAutoStartsAtTheEngineDefault8x() {
        assertEquals(8, AudioBufferLadder.ANDROID_AUTO_MULTIPLIERS[aa.initial().index])
    }

    @Test fun shortStreamsAreIgnored() {
        assertEquals(aa.initial(), aa.next(aa.initial(), 50, 10.0))
    }

    @Test fun tenCleanMinutesStepDownOnceAndNeverBelowTheFloor() {
        var s = aa.initial()
        s = aa.next(s, 0, 600.0); assertEquals(4, AudioBufferLadder.ANDROID_AUTO_MULTIPLIERS[s.index])
        s = aa.next(s, 0, 300.0); assertEquals(4, AudioBufferLadder.ANDROID_AUTO_MULTIPLIERS[s.index]) // hysteresis
        s = aa.next(s, 0, 300.0); assertEquals(2, AudioBufferLadder.ANDROID_AUTO_MULTIPLIERS[s.index])
        s = aa.next(s, 0, 6000.0); assertEquals(0, s.index)
        assertEquals(0, cp.next(cp.initial(), 0, 6000.0).index)
    }

    @Test fun morethanTwoUnderrunsAMinuteStepUpOnceAndStayBounded() {
        var s = AudioBufferLadder.State(0)
        s = aa.next(s, 5, 60.0); assertEquals(1, s.index)
        s = aa.next(s, 5, 60.0); assertEquals(2, s.index)
        s = aa.next(s, 50, 60.0); assertEquals(2, s.index)
        assertEquals(1, cp.next(cp.initial(), 9, 120.0).index)
    }

    @Test fun aFewStrayUnderrunsOnlyResetTheCleanClock() {
        val s = aa.next(AudioBufferLadder.State(1, 500), 1, 300.0)
        assertEquals(AudioBufferLadder.State(1, 0), s)
    }

    @Test fun storedStateSurvivesBadValues() {
        assertEquals(aa.initial(), aa.decode(null))
        assertEquals(aa.initial(), aa.decode("x"))
        assertEquals(2, aa.decode("9,5").index)
        assertEquals(AudioBufferLadder.State(1, 40), aa.decode(AudioBufferLadder.State(1, 40).encode()))
    }

    @Test fun sessionSettingsCarryTheLearnedStepOnlyForNormalDelay() {
        val values = com.carlink.core.connection.aa.AaSessionSettings.values(
            com.carlink.core.settings.UnifiedSettings(), com.carlink.core.core.Transport.USB, null,
            com.carlink.core.settings.VehicleProfile.GENERIC, "Car", 160, audioAuto = AudioBufferLadder.State(1, 30)).values
        assertEquals(true, values["carlink-audio-auto"])
        assertEquals(1, values["carlink-audio-level"])
        val off = com.carlink.core.connection.aa.AaSessionSettings.values(
            com.carlink.core.settings.UnifiedSettings(), com.carlink.core.core.Transport.USB, null,
            com.carlink.core.settings.VehicleProfile.GENERIC, "Car", 160).values
        assertEquals(false, off["carlink-audio-auto"])
    }

    @Test fun carPlayWirelessBufferFollowsTheStepOnlyOnNormal() {
        fun wireless(delay: com.carlink.core.settings.AudioDelay, step: Int) = com.carlink.core.connection.CarPlaySettingsPolicy.map(
            com.carlink.core.settings.UnifiedSettings(audioDelay = delay), com.carlink.core.settings.WirelessPath.WIFI_DIRECT,
            com.carlink.core.settings.VehicleProfile.GENERIC, false, appearance = com.carlink.core.connection.CarLinkAppearance.DARK,
            audioStep = step).wirelessMediaBufferMillis
        assertEquals(1000, wireless(com.carlink.core.settings.AudioDelay.NORMAL, 1))
        assertEquals(300, wireless(com.carlink.core.settings.AudioDelay.NORMAL, 0))
        assertEquals(300, wireless(com.carlink.core.settings.AudioDelay.LOW, 1))
    }
}
