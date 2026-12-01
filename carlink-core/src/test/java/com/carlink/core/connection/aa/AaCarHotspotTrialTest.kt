package com.carlink.core.connection.aa

import android.app.Application
import org.robolectric.RuntimeEnvironment
import com.carlink.core.core.Engine
import com.carlink.core.settings.ConnectionMethod
import com.carlink.core.settings.WifiEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class AaCarHotspotTrialTest {
    private val lines = mutableListOf<String>()
    private val trial = AaCarHotspotTrial(RuntimeEnvironment.getApplication()) { lines += it }
    private fun wifi(on: Boolean?) = WifiEnvironment(joinedNetworks = 1, joinedSsid = null, carHotspotOn = on)

    private fun decide(
        on: Boolean = true, byd: Boolean = true, engine: Engine = Engine.ANDROID_AUTO,
        method: ConnectionMethod = ConnectionMethod.AUTOMATIC, hotspot: Boolean? = true,
    ) = trial.decide(on, byd, engine, method, credentialsKnown = true, wifi = wifi(hotspot), autoStart = false, expToken = "exp=x")

    @Test fun outsideTheExperimentNothingIsReadOrLogged() {
        assertFalse(decide(on = false))
        assertFalse(decide(byd = false))
        assertFalse(decide(engine = Engine.CARPLAY))
        assertFalse(decide(method = ConnectionMethod.WIFI_DIRECT))
        assertTrue(lines.isEmpty())
        assertFalse(trial.active)
    }

    @Test fun insideTheExperimentTheDecisionIsLoggedOnceWithItsReason() {
        // Whether the radio is 5 GHz capable is the platform's answer (Robolectric's is "no"); the gates are in the policy test.
        decide()
        assertEquals(1, lines.size)
        assertTrue(lines.single(), lines.single().startsWith("PERF aahotspot decision first="))
        assertTrue(lines.single(), lines.single().contains("why="))
    }

    @Test fun anApThatDoesNotReportItsStateIsNotTried() {
        assertFalse(decide(hotspot = null))
        assertTrue(lines.single().contains("first=false"))
        assertFalse(trial.active)
    }

    private fun await(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out: $what")
            Thread.sleep(20)
        }
    }

    @Test fun aStartWhileTheTrialsApIsGoingDownDoesNotBuildOnIt() {
        decide()
        trial.switchedOn = true
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        assertTrue(trial.leave("runtime-LINK_TOO_WEAK", com.carlink.core.settings.WirelessPath.WIFI_DIRECT) { finished.set(true) })
        // The AP still reads as on in this window: it is not a first choice, and not a trial.
        val during = trial.releasing
        val first = decide(hotspot = true)
        if (during) {
            assertFalse(first)
            assertFalse(trial.active)
            assertTrue(lines.last(), lines.last().contains("why=releasing-previous-ap"))
        }
        await("release") { finished.get() }
        assertFalse(trial.releasing)
        assertFalse(trial.switchedOn)
        assertTrue(lines.any { it.startsWith("PERF aahotspot released") })
    }

    @Test fun anAbandonedTrialApIsSwitchedOffWithoutASymptom() {
        decide()
        trial.switchedOn = true
        trial.abandon()
        await("release") { lines.any { it.startsWith("PERF aahotspot released") } }
        assertTrue(lines.any { it.startsWith("PERF aahotspot abandoned") })
        assertFalse(lines.any { it.startsWith("PERF aahotspot fallback") })
        // An AP that is not ours is left alone.
        lines.clear()
        trial.abandon()
        assertTrue(lines.isEmpty())
    }

    @Test fun leavingWithNothingSwitchedOnByTheTrialUndoesNothing() {
        decide()
        lines.clear()
        var done = false
        assertFalse(trial.leave("CAR_HOTSPOT_DETAILS", com.carlink.core.settings.WirelessPath.WIFI_DIRECT) { done = true })
        assertFalse(done) // the caller carries on itself
        assertTrue(lines.last().contains("fallback from=CAR_HOTSPOT to=WIFI_DIRECT why=CAR_HOTSPOT_DETAILS ownAp=false"))
    }
}
