package com.carlink.core.connection

import android.app.Application
import android.os.Handler
import android.os.Looper
import com.carlink.core.core.Engine
import com.carlink.core.core.Transport
import com.carlink.core.settings.UnifiedSettings
import com.carlink.core.settings.VehicleProfile
import com.carlink.core.settings.WirelessPath
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The car stops searching and leaves its 2.4 GHz Wi-Fi for a Wi-Fi Direct phone, and always gets both back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class HomeWifiPauseTest {
    private val ran = mutableListOf<String>()
    private var answer: (String) -> String? = { "CARLINK_WIFI|OK|7|blocked" }
    private var enabled = true
    private var mhz = 2437
    private val store = object : HomeWifiPause.Store {
        override var paused: Int? = null
        override var scannersBlocked = false
    }
    private val pause = HomeWifiPause({ enabled }, { mhz }, { ran += it; answer(it) }, store, { it.run() },
        Handler(Looper.getMainLooper())) {}

    private fun active(phase: SessionState.Phase, path: WirelessPath? = WirelessPath.WIFI_DIRECT, transport: Transport = Transport.WIRELESS, engine: Engine = Engine.ANDROID_AUTO) =
        SessionState.Active(SessionRequest(engine, transport, "AA:BB:CC:DD:EE:FF", "Phone"), path, 1, phase)

    private fun connected() = pause.onState(active(SessionState.Phase.Connected))
    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    @Test fun pausesOnceConnectedAndJoinsAgainAfterTheSession() {
        pause.onState(active(SessionState.Phase.Starting))
        assertTrue("not before the phone is connected", ran.isEmpty())
        connected(); connected()
        assertEquals(listOf("pause leave"), ran)
        assertEquals(7, store.paused)
        pause.onState(SessionState.Idle)
        pass(29)
        assertEquals(listOf("pause leave"), ran)
        pass(2)
        assertEquals(listOf("pause leave", "resume 7 unblock"), ran)
        assertNull(store.paused)
    }

    @Test fun aReconnectWithinTheDelayKeepsThePause() {
        connected()
        pause.onState(SessionState.Idle); pass(10)
        pause.onState(active(SessionState.Phase.Starting)); pass(60)
        connected()
        assertEquals(listOf("pause leave"), ran)
    }

    @Test fun onNoWifiOrA5GhzOneTheSearchesStopAndTheCarStays() {
        answer = { if (it.startsWith("pause")) "CARLINK_WIFI|OK|-2|blocked" else "CARLINK_WIFI|OK|-2|unchanged" }
        for (other in listOf(0, 5200, 5745)) {
            mhz = other
            connected()
            assertEquals("pause stay", ran.last())
            pause.onState(SessionState.Idle); pass(31)
            assertEquals("resume -2 unblock", ran.last())
            assertNull(store.paused)
            assertFalse(store.scannersBlocked)
        }
    }

    @Test fun otherPathsAndTheSwitchOffLeaveTheCarAlone() {
        pause.onState(active(SessionState.Phase.Connected, WirelessPath.SAME_WIFI))
        pause.onState(active(SessionState.Phase.Connected, path = null, transport = Transport.USB))
        enabled = false
        connected()
        assertTrue(ran.isEmpty())
    }

    @Test fun aPermissionSomeoneElseTookAwayIsNotGivenBack() {
        answer = { "CARLINK_WIFI|OK|7|unchanged" }
        connected()
        pause.onState(SessionState.Idle); pass(31)
        assertEquals(listOf("pause leave", "resume 7 keep"), ran)
    }

    @Test fun aChangeOfEnginePausesAgainAndKeepsTheNetworkToJoin() {
        pause.onState(active(SessionState.Phase.Connected, engine = Engine.CARPLAY))
        mhz = 0
        answer = { "CARLINK_WIFI|OK|-2|unchanged" }
        connected()
        assertEquals(listOf("pause leave", "pause stay"), ran)
        pause.onState(SessionState.Idle); pass(31)
        assertEquals("resume 7 unblock", ran.last())
    }

    @Test fun aPauseLeftByAKilledProcessIsUndone() {
        store.paused = 7
        pause.recover()
        assertEquals(listOf("resume 7 keep"), ran)
        assertNull(store.paused)
    }

    @Test fun withoutAdbNothingIsLeftToUndo() {
        answer = { null }
        connected()
        assertNull(store.paused)
        assertEquals(listOf("pause leave"), ran)
    }

    @Test fun anUnclearPauseIsUndoneAndAFailedResumeIsTriedAgain() {
        answer = { if (it == "pause leave") "" else null }
        connected()
        assertEquals(listOf("pause leave", "resume -1 unblock"), ran)
        assertEquals(HomeWifiPause.NO_NETWORK, store.paused)
        pause.onState(SessionState.Idle)
        answer = { "CARLINK_WIFI|OK|-1|unchanged" }
        pass(31)
        assertEquals("resume -1 unblock", ran.last())
        assertNull(store.paused)
    }

    @Test fun batterySettingsReconnectOnlyThePhoneTheyReach() {
        val on = UnifiedSettings(shareCarData = true)
        val model = on.copy(evModel = com.carlink.core.ev.EvCarModel.TANG_86)
        assertTrue(model.needsReconnect(on, Engine.ANDROID_AUTO))
        assertFalse(model.needsReconnect(on, Engine.CARPLAY))
        assertTrue(on.copy(chargingPlugs = com.carlink.core.ev.EvPlugs.GB_T).needsReconnect(on, Engine.CARPLAY))
        assertTrue(on.needsReconnect(UnifiedSettings(shareCarData = false), Engine.ANDROID_AUTO))
        val off = UnifiedSettings(shareCarData = false)
        assertFalse(off.copy(evModel = com.carlink.core.ev.EvCarModel.TANG_86).needsReconnect(off, Engine.ANDROID_AUTO))
        assertFalse(on.copy(showAdvanced = !on.showAdvanced).needsReconnect(on, Engine.ANDROID_AUTO))
    }

    @Test fun onByDefaultForABydOnlyAndTheDriversChoiceWins() {
        assertTrue(UnifiedSettings().pausesHomeWifi(VehicleProfile.BYD_DILINK))
        assertFalse(UnifiedSettings().pausesHomeWifi(VehicleProfile.GENERIC))
        assertFalse(UnifiedSettings(pauseHomeWifi = false).pausesHomeWifi(VehicleProfile.BYD_DILINK))
        assertTrue(UnifiedSettings(pauseHomeWifi = true).pausesHomeWifi(VehicleProfile.GENERIC))
    }
}
