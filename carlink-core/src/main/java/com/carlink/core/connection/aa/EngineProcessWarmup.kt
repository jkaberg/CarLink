package com.carlink.core.connection.aa

import android.media.MediaCodecList
import android.os.Process
import com.carlink.core.diagnostics.EventLog
import com.andrerinas.openheadunit.ssl.ConscryptInitializer
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext

/**
 * Loads, on one low-priority thread of the ":aa" process, what the first Android Auto session
 * would otherwise pay for on its way to the first frame: the TLS provider and its SSLContext, and
 * the platform's codec list (the first [MediaCodecList] read loads the codec HAL). Started when the
 * process is created, which a prewarm or a first command does; never touches the engine's own
 * objects, so it cannot change behaviour, only what is already loaded.
 */
object EngineProcessWarmup {
    private val started = AtomicBoolean(false)

    fun start(run: (() -> Unit) -> Unit = ::onThread) {
        if (!started.compareAndSet(false, true)) return
        run {
            val t0 = android.os.SystemClock.elapsedRealtime()
            runCatching { ConscryptInitializer.initialize() }
            runCatching { SSLContext.getInstance("TLS").init(null, null, null) }
            runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.size }
            EventLog.add("CarLink", "Android Auto process warm-up took ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        }
    }

    private fun onThread(work: () -> Unit) {
        Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            work()
        }, "carlink-aa-warmup").start()
    }
}
