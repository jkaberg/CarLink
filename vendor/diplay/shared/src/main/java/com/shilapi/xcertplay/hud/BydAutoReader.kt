package com.shilapi.xcertplay.hud

import android.annotation.SuppressLint
import android.content.Context
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import com.shilapi.xcertplay.adb.AdbKeys
import com.shilapi.xcertplay.adb.LocalAdb
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * CarLink: the car's values through one helper that stays, instead of a new `service call` process per
 * value (speed and gear alone started about eight a second on a DiLink 3). [BydAdbShell] offers it each
 * command; [read] answers the plain autoservice reads in `service call`'s own format and returns null for
 * everything else and for every failure, which then goes the old way. The helper only ever reads.
 */
internal class BydAutoReader(
    private val open: (Context) -> Exchange?,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** One request, one reply; null when the link is gone. */
    interface Exchange {
        fun send(request: String, timeoutMillis: Int): String?
        fun close()
    }

    private var link: Exchange? = null
    private var usedAt = 0L
    private var failures = 0
    private var retryAt = 0L

    @Synchronized
    fun read(context: Context, command: String): String? {
        val request = request(command) ?: return null
        val at = now()
        if (at < retryAt) return null
        // The helper ends itself when idle; do not wait on one that is about to.
        if (link != null && at - usedAt > IDLE_MILLIS / 2) close()
        val fresh = link == null
        val current = link ?: open(context)?.also { link = it } ?: return failed(at)
        val reply = current.send(request, if (fresh) START_MILLIS else READ_MILLIS)
        if (reply == null || !reply.startsWith(REPLY)) {
            close()
            return failed(at)
        }
        usedAt = at
        failures = 0
        return reply
    }

    @Synchronized
    fun close() {
        link?.let { runCatching { it.close() } }
        link = null
    }

    private fun failed(at: Long): String? {
        failures++
        // Each failure costs the caller a wait, so back off: 5 s, 10 s, 20 s ... 5 min.
        retryAt = at + (FIRST_RETRY_MILLIS shl (failures - 1).coerceAtMost(6)).coerceAtMost(MAX_RETRY_MILLIS)
        return null
    }

    companion object {
        private const val TAG = "DiPlay-BYD-Reader"
        private val READ = Regex("service call autoservice ([57]) i32 (-?\\d{1,11}) i32 (-?\\d{1,11})")
        internal const val REPLY = "Result: Parcel("
        internal const val IDLE_MILLIS = 120_000L
        private const val START_MILLIS = 8_000
        private const val READ_MILLIS = 2_000
        private const val FIRST_RETRY_MILLIS = 5_000L
        private const val MAX_RETRY_MILLIS = 300_000L

        /** `5 1011 555745336` for a plain read of one value, null for anything else. */
        internal fun request(command: String): String? {
            val (code, device, id) = READ.matchEntire(command.trim())?.destructured ?: return null
            if (device.toIntOrNull() == null || id.toIntOrNull() == null) return null
            return "$code $device $id"
        }

        /** The app's one helper, shared by every reader. */
        val shared = BydAutoReader({ app ->
            val client = LocalAdb(AdbKeys.load(app))
            val apk = "'" + app.applicationInfo.sourceDir.replace("'", "'\\''") + "'"
            val stream = if (client.connect(mayAsk = false) == LocalAdb.Access.READY) {
                client.openShell("CLASSPATH=$apk app_process /system/bin ${BydAutoReaderTool::class.java.name}")
            } else null
            if (stream == null) {
                client.close()
                null
            } else {
                Log.i(TAG, "car reader started")
                object : Exchange {
                    override fun send(request: String, timeoutMillis: Int) =
                        stream.exchangeBounded(request, timeoutMillis)?.replace("\r", "")?.trim()
                    override fun close() {
                        stream.close()
                        client.close()
                    }
                }
            }
        })
    }
}

/**
 * CarLink: runs under the head unit's adb shell through app_process. Each input line is a read, "code
 * device id"; the reply is the line `service call` would print (without its text column), then "done".
 * Ends with its input, or after [BydAutoReader.IDLE_MILLIS] without a request.
 */
object BydAutoReaderTool {
    private val LINE = Regex("([57]) (-?\\d{1,11}) (-?\\d{1,11})")

    @JvmStatic
    fun main(args: Array<String>) {
        val last = AtomicLong(System.nanoTime())
        Thread {
            while (System.nanoTime() - last.get() < TimeUnit.MILLISECONDS.toNanos(BydAutoReader.IDLE_MILLIS)) Thread.sleep(5_000)
            System.exit(0)
        }.apply { isDaemon = true }.start()
        var service: IBinder? = null
        try {
            while (true) {
                val line = readLine() ?: break
                last.set(System.nanoTime())
                val (code, device, id) = LINE.matchEntire(line.trim())?.destructured ?: break
                val reply = runCatching {
                    val binder = service?.takeIf { it.isBinderAlive } ?: autoservice().also { service = it }
                    transact(binder, code.toInt(), device.toInt(), id.toInt())
                }.getOrElse { "error ${it.javaClass.simpleName}" }
                print("$reply\ndone\n")
                System.out.flush()
            }
        } finally {
            System.exit(0)
        }
    }

    @SuppressLint("PrivateApi")
    private fun autoservice(): IBinder = Class.forName("android.os.ServiceManager")
        .getMethod("getService", String::class.java).invoke(null, "autoservice") as IBinder

    private fun transact(binder: IBinder, code: Int, device: Int, id: Int): String {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(binder.interfaceDescriptor.orEmpty())
            data.writeInt(device)
            data.writeInt(id)
            check(binder.transact(code, data, reply, 0)) { "unknown transaction" }
            reply.setDataPosition(0)
            return format(IntArray((reply.dataSize() / 4).coerceAtMost(16)) { reply.readInt() })
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    internal fun format(words: IntArray): String =
        words.joinToString(" ", BydAutoReader.REPLY, " '')") { "%08x".format(java.util.Locale.ROOT, it) }
}
