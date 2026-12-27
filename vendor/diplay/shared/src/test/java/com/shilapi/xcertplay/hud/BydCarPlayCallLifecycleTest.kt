package com.shilapi.xcertplay.hud

import android.content.Context
import com.shilapi.xcertplay.iap2.message.Iap2Messages
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** CarLink: the call card through a fake SDK instrument device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
class BydCarPlayCallLifecycleTest {
    private class Car : BydInstrumentApi {
        val writes = CopyOnWriteArrayList<String>()
        @Volatile var present = true
        @Volatile var refuse: String? = null
        private val ids = CopyOnWriteArrayList<String>()
        override fun available() = present
        override fun fid(symbol: String): Int {
            ids.addIfAbsent(symbol)
            return ids.indexOf(symbol)
        }
        override fun setState(device: Int, fid: Int, value: Int) = record("${ids[fid]}=$value")
        override fun setInfo(device: Int, fid: Int, value: ByteArray) = record("${ids[fid]}=${String(value, Charsets.UTF_16LE)}")
        private fun record(write: String): Int {
            writes += write
            return if (refuse == write) -1 else 0
        }
    }

    private val car = Car()
    private val app get() = RuntimeEnvironment.getApplication()
    private val writer get() = ReflectionHelpers.getField<ExecutorService>(BydCarPlayCall, "writer")
    private val prefs get() = app.getSharedPreferences("carlink_byd_call", Context.MODE_PRIVATE)
    private fun drain() { writer.submit {}.get(5, TimeUnit.SECONDS) }
    private fun call(status: Int, id: String = "a") = Iap2Messages.buildRaw(CarPlayCallState.CALL_STATE_UPDATE) {
        u8(2, status); string(4, id)
    }
    private val ended = listOf("SET_CALL_STATE_SET=0", "SET_CMD_BTCALL_STATE_SET=5",
        "INSTRUMENT_CALL_STATE_SET=2", "Audio.AUDIO_CARPLAY_CALL_STATUS=1")

    @Before fun setup() {
        drain()
        ReflectionHelpers.getField<CarPlayCallState>(BydCarPlayCall, "state").clear()
        ReflectionHelpers.setField(BydCarPlayCall, "shown", null)
        ReflectionHelpers.setField(BydCarPlayCall, "cleanupPending", false)
        BydCarPlayCall.car = car
        prefs.edit().clear().commit()
        BydOutputSettings.setCarPlayCalls(app, false)
        BydCarPlayCall.attach(app)
        drain()
    }

    @After fun cleanup() {
        car.refuse = null
        BydCarPlayCall.end(); drain()
        BydCarPlayCall.car = BydInstrument
    }

    @Test fun defaultOffTracksTheCallWithoutAnyWrite() {
        BydCarPlayCall.onFrame(call(2)); drain()
        assertNotNull(BydCarPlayCall.current())
        assertTrue(car.writes.isEmpty())
    }

    @Test fun aCallIsShownAndEnded() {
        BydOutputSettings.setCarPlayCalls(app, true)
        BydCarPlayCall.onFrame(call(2)); drain()
        assertEquals(listOf("SET_CALL_STATE_SET=1", "SET_CMD_BTCALL_STATE_SET=2", "INSTRUMENT_CALL_STATE_SET=1",
            "INSTRUMENT_CALL_INFO_SET="), car.writes.toList())
        assertTrue(prefs.getBoolean("on_car", false))
        car.writes.clear()
        BydCarPlayCall.end(); drain()
        assertEquals(ended, car.writes.toList())
        assertFalse(prefs.getBoolean("on_car", true))
    }

    @Test fun aCallLeftByAnEarlierProcessIsEndedAtTheNextStart() {
        prefs.edit().putBoolean("on_car", true).commit()
        BydCarPlayCall.sessionStarted(); drain()
        assertEquals(ended, car.writes.toList())
        assertFalse(prefs.getBoolean("on_car", true))
    }

    @Test fun disablingBeforeAQueuedUpdateRunsPreventsLateWrites() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        writer.execute { entered.countDown(); release.await(5, TimeUnit.SECONDS) }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        try {
            BydOutputSettings.setCarPlayCalls(app, true)
            BydCarPlayCall.onFrame(call(2))
            BydOutputSettings.setCarPlayCalls(app, false)
            BydCarPlayCall.settingChanged(false)
        } finally { release.countDown() }
        drain()
        assertTrue(car.writes.isEmpty())
    }

    @Test fun aRefusedShowIsEndedBeforeItsOneRetry() {
        BydOutputSettings.setCarPlayCalls(app, true)
        car.refuse = "SET_CMD_BTCALL_STATE_SET=2"
        BydCarPlayCall.onFrame(call(2)); drain()
        assertNull(ReflectionHelpers.getField<Any?>(BydCarPlayCall, "shown"))
        car.refuse = null
        car.writes.clear()
        ReflectionHelpers.getField<ScheduledFuture<*>>(BydCarPlayCall, "retry").get(5, TimeUnit.SECONDS)
        drain()
        assertEquals(ended, car.writes.take(4))
        assertNotNull(ReflectionHelpers.getField<Any?>(BydCarPlayCall, "shown"))
    }

    @Test fun aRefusedEndStaysPendingForTheNextCleanup() {
        BydOutputSettings.setCarPlayCalls(app, true)
        BydCarPlayCall.onFrame(call(2)); drain()
        car.refuse = "SET_CALL_STATE_SET=0"
        BydCarPlayCall.end(); drain()
        assertTrue(prefs.getBoolean("on_car", false))
        car.refuse = null
        BydCarPlayCall.end(); drain()
        assertFalse(prefs.getBoolean("on_car", true))
    }

    @Test fun withoutTheSdkNothingIsWrittenOrRemembered() {
        car.present = false
        BydOutputSettings.setCarPlayCalls(app, true)
        BydCarPlayCall.onFrame(call(2)); drain()
        assertTrue(car.writes.isEmpty())
        assertFalse(prefs.getBoolean("on_car", false))
    }
}
