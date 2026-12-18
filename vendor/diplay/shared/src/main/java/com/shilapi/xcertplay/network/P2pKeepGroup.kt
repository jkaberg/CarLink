package com.shilapi.xcertplay.network

import android.net.wifi.p2p.WifiP2pManager
import android.os.HandlerThread
import com.shilapi.xcertplay.compat.closeCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * CarLink: the host keeps the Wi-Fi Direct group up between CarPlay sessions (experiment
 * `p2p-keep-group`). [WifiP2pGroupManager.close] then hands its channel to [hold] instead of removing
 * the group, and the next session reads the live group under the stable pair (readLive). The host
 * removes it with [release] (idle for long, screen off, the driver left, another engine).
 * Only the stable identity is ever kept: a random pair has no later session to serve.
 */
object P2pKeepGroup {
    /** Set by the host per session: a close leaves the group up. */
    @Volatile @JvmField var keepOnClose: Boolean = false

    /** The group frequency to ask for first (MHz, 5 GHz non-DFS) while the car's own Wi-Fi is not joined; 0: none. */
    @Volatile @JvmField var fixedFrequencyMhz: Int = 0

    /** The host's PERF line sink (`PERF p2pkeep ...`), or null. */
    @Volatile @JvmField var log: ((String) -> Unit)? = null

    class Held(val channel: WifiP2pManager.Channel, val thread: HandlerThread, val name: String)

    private var held: Held? = null

    /** Whether a close keeps the group: asked, the stable pair is in use and the group exists. */
    @JvmStatic
    fun keepsOnClose(keepOnClose: Boolean, stableName: String?, groupExists: Boolean): Boolean =
        keepOnClose && stableName != null && groupExists

    /** First request frequency for a bring-up with no joined station; null when the soft choice does not apply. */
    @JvmStatic
    fun softFirst(fixedMhz: Int, stationFrequency: Int?): Int? =
        fixedMhz.takeIf { stationFrequency == null && it in FIVE_GHZ_NON_DFS }

    @JvmStatic
    @Synchronized
    fun hasKept(): Boolean = held != null

    /**
     * Takes over [handle] (the group stays up). The previous handle's channel is closed now: the
     * group is already under this one, so closing the older channel does not touch it.
     */
    @Synchronized
    fun hold(handle: Held) {
        val old = held
        held = handle
        if (old != null && old.channel !== handle.channel) closeHandle(old)
    }

    /** Closes the channel of a kept handle without removing the group (a new session adopted it). */
    @Synchronized
    fun dropHandle() {
        held?.let(::closeHandle)
        held = null
    }

    /** Removes the kept group, if there is one, and closes its channel. True when a group was kept. */
    @JvmStatic
    fun release(manager: WifiP2pManager?): Boolean {
        val handle = synchronized(this) { held.also { held = null } } ?: return false
        if (manager != null) {
            val done = CountDownLatch(1)
            runCatching {
                manager.requestGroupInfo(handle.channel) { group ->
                    if (group != null && group.isGroupOwner && group.networkName == handle.name) {
                        manager.removeGroup(handle.channel, object : WifiP2pManager.ActionListener {
                            override fun onSuccess() = done.countDown()
                            override fun onFailure(reason: Int) = done.countDown()
                        })
                    } else done.countDown()
                }
            }.onFailure { done.countDown() }
            runCatching { done.await(REMOVE_WAIT_MILLIS, TimeUnit.MILLISECONDS) }
        }
        closeHandle(handle)
        return true
    }

    private fun closeHandle(handle: Held) {
        runCatching { handle.channel.closeCompat() }
        runCatching { handle.thread.quitSafely() }
    }

    private const val REMOVE_WAIT_MILLIS = 2_000L
    /** Non-DFS 20 MHz channels 36-48 and 149-165. */
    private val FIVE_GHZ_NON_DFS = setOf(5180, 5200, 5220, 5240, 5745, 5765, 5785, 5805, 5825)
}
