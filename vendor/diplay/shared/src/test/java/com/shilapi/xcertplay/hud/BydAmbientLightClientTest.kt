package com.shilapi.xcertplay.hud

import com.carlink.byd.BydCarApi
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** CarLink: a lamp session through a fake SDK. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
class BydAmbientLightClientTest {
    private class Lamp : BydCarApi {
        private val names = mutableListOf<String>()
        private val values = mutableMapOf("SET_HAS_INTERIOR_ATMOSPHERE_LAMP" to 1, "SET_IAL_FRONT_COLOR" to 7,
            "SET_IAL_BACK_COLOR" to 7, "SET_IAL_FRONT_BRIGHTNESS" to 2, "SET_IAL_BACK_BRIGHTNESS" to 2,
            "SET_INTERIOR_ATMOSPHERE_LAMP_AREA" to 3)
        fun color() = values.getValue("SET_IAL_FRONT_COLOR")
        override fun fid(symbol: String): Int {
            val name = symbol.removePrefix("Setting.")
            if (name !in names) names += name
            return names.indexOf(name)
        }
        override fun getInt(device: Int, fid: Int) = values[names[fid]]
        override fun setIntArray(device: Int, fids: IntArray, values: IntArray): Int {
            val (color, brightness, area) = values.toList()
            if (area != 2) write("FRONT", color, brightness)
            if (area != 1) write("BACK", color, brightness)
            this.values["SET_INTERIOR_ATMOSPHERE_LAMP_AREA"] = area
            return 0
        }
        private fun write(zone: String, color: Int, brightness: Int) {
            values["SET_IAL_${zone}_COLOR"] = color
            values["SET_IAL_${zone}_BRIGHTNESS"] = brightness
        }
        override fun setInt(device: Int, fid: Int, value: Int): Int {
            values["SET_INTERIOR_ATMOSPHERE_LAMP_AREA"] = value
            return 0
        }
        override fun getFloat(device: Int, fid: Int): Float? = null
        override fun getBuffer(device: Int, fid: Int): ByteArray? = null
        override fun setBuffer(device: Int, fid: Int, value: ByteArray): Int? = null
        override fun deviceType(name: String): Int? = null
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private val lamp = Lamp()
    private val original = BydAmbientLightClient.State(7, 7, 2, 2, 3)

    @Before fun forget() {
        app.getSharedPreferences("carlink_byd_ambient", 0).edit().clear().commit()
    }

    private fun <T> await(future: java.util.concurrent.CompletableFuture<T>) = future.get(5, TimeUnit.SECONDS)

    @Test fun stopWritesTheOriginalBack() {
        val client = BydAmbientLightClient(app, lamp)
        assertEquals(original, await(client.begin()))
        assertEquals(false, await(client.apply(3, 20, 6)).held)
        assertEquals(20, lamp.color())
        assertEquals(original, await(client.stop()))
        assertEquals(7, lamp.color())
        client.close()
    }

    @Test fun aSessionThatNeverStoppedIsRestoredByTheNextOne() {
        val first = BydAmbientLightClient(app, lamp)
        await(first.begin())
        await(first.apply(3, 20, 6))
        val next = BydAmbientLightClient(app, lamp) // the first process died without a stop
        assertEquals(original, await(next.begin()))
        await(next.stop())
        assertEquals(7, lamp.color())
        next.close()
    }
}
