package com.shilapi.xcertplay.hud

import android.content.Context
import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** CarLink: the helper that stays, against a fake link. */
class BydAutoReaderTest {
    private val context: Context = ContextWrapper(null)
    private var clock = 1_000L
    private var opened = 0
    private var closed = 0
    private val sent = mutableListOf<String>()
    private var answer: String? = "Result: Parcel(00000000 00000004 '')"
    private val reader = BydAutoReader({
        opened++
        object : BydAutoReader.Exchange {
            override fun send(request: String, timeoutMillis: Int): String? { sent += request; return answer }
            override fun close() { closed++ }
        }
    }, { clock })

    @Test fun `only plain reads are taken`() {
        assertEquals("5 1011 555745336", BydAutoReader.request(BydWheelSpeed.GEAR))
        assertEquals("7 1013 -1807745016", BydAutoReader.request(BydWheelSpeed.SPEED))
        assertNull(BydAutoReader.request("service call autoservice 6 i32 1011 i32 1 i32 1"))
        assertNull(BydAutoReader.request("service call AutoContainer 2 i32 1000 i32 16 s16 \"\""))
        assertNull(BydAutoReader.request("${BydWheelSpeed.GEAR}; reboot"))
        assertNull(BydAutoReader.request("service call autoservice 5 i32 1011 i32 99999999999"))
    }

    @Test fun `one helper answers every read`() {
        repeat(3) { assertEquals(4, BydParcel.value(reader.read(context, BydWheelSpeed.GEAR))) }
        assertEquals(1, opened)
        assertEquals(3, sent.size)
    }

    @Test fun `a failure falls back, waits, then starts a new helper`() {
        answer = null
        assertNull(reader.read(context, BydWheelSpeed.GEAR))
        assertEquals(1, closed)
        clock += 4_000
        assertNull(reader.read(context, BydWheelSpeed.GEAR))
        assertEquals(1, opened)
        answer = "Result: Parcel(00000000 00000001 '')"
        clock += 2_000
        assertEquals(1, BydParcel.value(reader.read(context, BydWheelSpeed.GEAR)))
        assertEquals(2, opened)
    }

    @Test fun `a helper about to end itself is replaced`() {
        reader.read(context, BydWheelSpeed.GEAR)
        clock += BydAutoReader.IDLE_MILLIS
        reader.read(context, BydWheelSpeed.GEAR)
        assertEquals(2, opened)
        assertEquals(1, closed)
    }

    private val song = "CLASSPATH=/data/app/a==/base.apk app_process /system/bin ${BydClusterSongTool::class.java.name} 11 1 U29uZw=="
    private val watch = "CLASSPATH='/data/app/a==/base.apk' app_process /system/bin ${BydCarPlayCallTool::class.java.name} watch /data/local/tmp/t com.carlink.app 42"

    @Test fun `the song and call tools go through the helper`() {
        assertEquals("song 11 1 U29uZw==", BydAutoReader.request(song))
        assertEquals("call watch /data/local/tmp/t com.carlink.app 42", BydAutoReader.request(watch))
        assertNull(BydAutoReader.request("setsid nohup sh -c '$song' &"))
        assertNull(BydAutoReader.request("$song; reboot"))
        assertNull(BydAutoReader.request(song.replace("BydClusterSongTool", "Other")))
        answer = "source=0\nstate=0\ntext=0"
        assertEquals(answer, reader.read(context, song))
        answer = ""
        assertNull("an empty reply is a failure", reader.read(context, song))
    }

    @Test fun `a helper that watches a call is kept`() {
        answer = BydAutoReader.WATCH_STARTED
        reader.read(context, watch)
        clock += 10 * BydAutoReader.IDLE_MILLIS
        answer = "write=0"
        reader.read(context, song)
        assertEquals(1, opened)
    }

    @Test fun `the reply reads like service call's`() {
        val reply = BydAutoReaderTool.format(intArrayOf(0, java.lang.Float.floatToIntBits(36f)))
        assertEquals(10.0, BydWheelSpeed.metersPerSecond(reply)!!, 0.001)
        assertEquals(-5, BydParcel.value(BydAutoReaderTool.format(intArrayOf(0, -5))))
    }
}
