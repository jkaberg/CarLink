package com.shilapi.xcertplay.hud

import android.content.Context
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// CarLink: the rhythm runs only from the app's own process and BYD's SDK (no ADB helper), so the helper's tests are gone.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class BydCarMusicRhythmTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val direct = FakeCall()

    @Before fun useFakes() {
        BydCarMusicRhythm.setPlaying(context, false)
        settle()
        BydCarMusicRhythm.call = direct
    }

    @After fun restore() {
        BydCarMusicRhythm.setPlaying(context, false)
        settle()
        BydCarMusicRhythm.call = BydCarMusicRhythmDirect
    }

    @Test fun aDirectStartIsStoppedDirectly() {
        play(true)
        assertEquals(1, direct.starts)
        play(false)
        assertEquals(1, direct.stops)
    }

    @Test fun aFailedStartIsNeverStopped() {
        direct.works = false
        play(true)
        play(false)
        assertEquals(1, direct.starts)
        assertEquals(0, direct.stops)
    }

    @Test fun supportIsCheckedWithoutStarting() {
        assertTrue(BydCarMusicRhythm.checkSupport(context).get(2, TimeUnit.SECONDS))
        direct.works = false
        assertFalse(BydCarMusicRhythm.checkSupport(context).get(2, TimeUnit.SECONDS))
        assertEquals(2, direct.checks)
        assertEquals(0, direct.starts)
    }

    @Test fun theTangStopTakesTheTokenAndTheHanStopTakesOnlyThePackage() {
        val token = android.os.Binder()
        val tang = FakeTangAudio()
        BydCarMusicRhythmTool.find(tang).apply { startRhythm(token); stopRhythm(token) }
        assertEquals(listOf("start com.byd.mediacenter", "stop com.byd.mediacenter token"), tang.calls)

        val han = FakeHanAudio()
        BydCarMusicRhythmTool.find(han).apply { startRhythm(token); stopRhythm(token) }
        assertEquals(listOf("start com.byd.mediacenter", "stop com.byd.mediacenter"), han.calls)
    }

    @Test fun aServiceWithoutBothCallsIsNotSupported() {
        assertFalse(runCatching { BydCarMusicRhythmTool.find(Any()) }.isSuccess)
        assertFalse(runCatching { BydCarMusicRhythmTool.find(StartOnlyAudio()) }.isSuccess)
    }

    class FakeTangAudio {
        val calls = mutableListOf<String>()
        fun startAudioOutput(pkg: String, callback: android.os.IBinder?) { calls += "start $pkg" }
        fun stopAudioOutput(pkg: String, callback: android.os.IBinder?) { calls += "stop $pkg token" }
    }

    class FakeHanAudio {
        val calls = mutableListOf<String>()
        fun startAudioOutput(pkg: String, callback: android.os.IBinder?) { calls += "start $pkg" }
        fun stopAudioOutput(pkg: String) { calls += "stop $pkg" }
    }

    class StartOnlyAudio {
        fun startAudioOutput(pkg: String, callback: android.os.IBinder?) = Unit
    }

    @Test fun bandsGoOutOnlyWhileTheRhythmRuns() {
        val bands = IntArray(16) { 1 + it % 15 }
        BydCarMusicRhythm.sendBands(context, bands)
        settle()
        assertEquals(0, direct.bandSends)
        play(true)
        BydCarMusicRhythm.sendBands(context, bands)
        settle()
        assertEquals(1, direct.bandSends)
        assertTrue(bands.contentEquals(direct.lastBands))
        play(false)
        BydCarMusicRhythm.sendBands(context, bands)
        settle()
        assertEquals(1, direct.bandSends)
    }

    @Test fun invalidBandsAreNeverSent() {
        play(true)
        BydCarMusicRhythm.sendBands(context, IntArray(16) { 0 })
        BydCarMusicRhythm.sendBands(context, IntArray(16) { 16 })
        BydCarMusicRhythm.sendBands(context, IntArray(15) { 5 })
        settle()
        assertEquals(0, direct.bandSends)
    }

    @Test fun bandFeatureIdsFollowBydsSixteenConsecutiveIds() {
        val ids = BydCarMusicRhythmBands.featureIds()
        assertEquals(16, ids.size)
        assertEquals(774897672, ids.first())
        assertEquals(774897732, ids.last())
    }

    private fun play(value: Boolean) {
        BydCarMusicRhythm.setPlaying(context, value)
        settle()
    }

    private fun settle() {
        val executor = BydCarMusicRhythm::class.java.getDeclaredField("executor").apply { isAccessible = true }
            .get(BydCarMusicRhythm) as ExecutorService
        executor.submit {}.get(2, TimeUnit.SECONDS)
    }

    private class FakeCall : BydCarMusicRhythmCall {
        var works = true
        var checks = 0
        var starts = 0
        var stops = 0
        var bandSends = 0
        var lastBands: IntArray? = null
        override fun supported(context: Context) = works.also { checks++ }
        override fun start(context: Context) = works.also { starts++ }
        override fun stop(context: Context) { stops++ }
        override fun sendBands(context: Context, bands: IntArray): Boolean {
            bandSends++
            lastBands = bands
            return true
        }
    }
}
