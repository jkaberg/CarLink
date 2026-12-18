package com.carlink.core.learn

import android.content.Context
import com.carlink.core.connection.AaResolution
import com.carlink.core.connection.PicturePolicy
import com.carlink.core.connection.SessionPlan
import com.carlink.core.core.Engine
import com.carlink.core.core.Transport
import com.carlink.core.settings.WirelessPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AdaptiveTest {
    private val store = MemoryLearnedStore()
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val aaCeiling = PicturePolicy.ENGINE_DEFAULTS.copy(aaFps = 60, aaResolved = AaResolution.P1080)
    private fun plan(engine: Engine, phone: String = "AA:BB:CC:DD:EE:01") =
        SessionPlan(engine, Transport.WIRELESS, WirelessPath.WIFI_DIRECT, phone, "Phone")

    @Before fun setUp() = Adaptive.useStore(store)
    @After fun tearDown() = Adaptive.useStore(null)

    private fun badAaSession(applied: Adaptive.Applied) {
        Adaptive.begin(context, Engine.ANDROID_AUTO, applied, 60, "car")
        val q = SessionQuality(60); repeat(60) { q.addAndroidAutoWindow(5000, 100, 150, 20, 0, 0) }
        Adaptive.onAndroidAutoQuality(context, q.encode())
    }

    @Test fun aBadAndroidAutoSessionLowersTheNextSessionsPictureByOneRungForThatPhoneOnly() {
        val first = Adaptive.applyPicture(context, Engine.ANDROID_AUTO, plan(Engine.ANDROID_AUTO), aaCeiling, "car")
        assertEquals(0, first.offset)
        assertEquals(aaCeiling, first.choice)
        badAaSession(first)
        val second = Adaptive.applyPicture(context, Engine.ANDROID_AUTO, plan(Engine.ANDROID_AUTO), aaCeiling, "car")
        assertEquals(1, second.offset)
        assertEquals(30, second.choice.aaFps)
        val otherPhone = Adaptive.applyPicture(context, Engine.ANDROID_AUTO, plan(Engine.ANDROID_AUTO, "AA:BB:CC:DD:EE:02"), aaCeiling, "car")
        assertEquals(0, otherPhone.offset)
        val otherCar = Adaptive.applyPicture(context, Engine.ANDROID_AUTO, plan(Engine.ANDROID_AUTO), aaCeiling, "other car")
        assertEquals(0, otherCar.offset)
    }

    @Test fun aSessionThatNeverReportsChangesNothing() {
        val a = Adaptive.applyPicture(context, Engine.ANDROID_AUTO, plan(Engine.ANDROID_AUTO), aaCeiling, "car")
        Adaptive.begin(context, Engine.ANDROID_AUTO, a, 60, "car")
        Adaptive.begin(context, Engine.ANDROID_AUTO, a, 60, "car") // the first never ended
        assertEquals(0, Adaptive.applyPicture(context, Engine.ANDROID_AUTO, plan(Engine.ANDROID_AUTO), aaCeiling, "car").offset)
    }

    @Test fun carPlayWindowsAreJudgedWhenTheSessionFinishes() {
        val ceiling = PicturePolicy.ENGINE_DEFAULTS.copy(carPlayFps = 30, carPlayScalePercent = 100)
        val applied = Adaptive.applyPicture(context, Engine.CARPLAY, plan(Engine.CARPLAY), ceiling, "car")
        Adaptive.begin(context, Engine.CARPLAY, applied, 30, "car")
        repeat(70) { Adaptive.onCarPlayVideoWindow(5.0, 29.0, 12.0, 60, 0) }
        Adaptive.finish(context)
        assertEquals(1, Adaptive.applyPicture(context, Engine.CARPLAY, plan(Engine.CARPLAY), ceiling, "car").offset)
    }

    @Test fun carPlayUnderrunsRaiseTheMusicBufferAndAndroidAutoReportsItsOwnState() {
        Adaptive.begin(context, Engine.CARPLAY, null, 30, "car")
        repeat(12) { Adaptive.onCarPlayAudioWindow("MEDIA", 3, 5000, true) }
        Adaptive.onCarPlayAudioWindow("MEDIA", 99, 5000, false) // not playing: ignored
        Adaptive.onCarPlayAudioWindow("NAVIGATION", 99, 5000, true) // not music: ignored
        Adaptive.finish(context)
        assertEquals(1, Adaptive.audioState(context, Engine.CARPLAY, "car").index)
        Adaptive.onAndroidAutoAudio(context, "state=1,0;underruns=0;seconds=700")
        assertEquals(1, Adaptive.audioState(context, Engine.ANDROID_AUTO).index)
    }

    @Test fun resetClearsTheLadderAndTheAudioStep() {
        badAaSession(Adaptive.applyPicture(context, Engine.ANDROID_AUTO, plan(Engine.ANDROID_AUTO), aaCeiling, "car"))
        assertTrue(store.keys().isNotEmpty())
        store.clear()
        assertEquals(0, Adaptive.applyPicture(context, Engine.ANDROID_AUTO, plan(Engine.ANDROID_AUTO), aaCeiling, "car").offset)
    }

    @Test fun aSessionWritesOnePerfSessionLineWithBothProcessesSides() {
        com.carlink.core.diagnostics.EventLog.clear()
        val a = Adaptive.applyPicture(context, Engine.ANDROID_AUTO, plan(Engine.ANDROID_AUTO), aaCeiling, "car")
        Adaptive.begin(context, Engine.ANDROID_AUTO, a, 60, "car", transport = "wireless", path = "wifi_direct", safe = "off", now = 1_000)
        Adaptive.noteEnd("phone-left", now = 61_000)
        Adaptive.noteEnd("driver", now = 70_000) // the first reason stands
        val q = SessionQuality(60); repeat(12) { q.addAndroidAutoWindow(5000, 290, 300, 0, 0, 0) }
        val ping = com.carlink.core.perf.SessionSummary.Ping(12, 40, 200, 55, 1, 0, 0)
        Adaptive.onAndroidAutoQuality(context, q.encode() + ";" + com.carlink.core.perf.SessionSummary.encodeAa(58.0, 4800, ping, 0, 55, 8))
        val lines = com.carlink.core.diagnostics.EventLog.entries.value.map { it.message }.filter { it.startsWith("PERF session ") }
        assertEquals(lines.toString(), 1, lines.size)
        val line = lines.single()
        listOf("android_auto", "transport=wireless", "path=wifi_direct", "dur-s=60", "end=phone-left", "ttff-ms=4800", "fps-p50=58",
            "ping-rtt-p50=12", "ping-rtt-p95=40", "ping-rtt-max=200", "safe-picture=off", "audio-buffer=8x", "exp-session=0")
            .forEach { assertTrue("$it in $line", line.contains(it)) }
    }
}
