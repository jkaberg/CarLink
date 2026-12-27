package com.shilapi.xcertplay.hud

import android.content.Context
import android.util.Log
import com.shilapi.xcertplay.iap2.body.Iap2BodyReader
import com.shilapi.xcertplay.iap2.wire.Iap2Frame
import com.shilapi.xcertplay.telecom.PhoneAudioRoute
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** What the car shows for the CarPlay call: the phase and the caller, and since when it is connected. */
data class CarPlayCallCard(val phase: Phase, val name: String, val activeSinceMillis: Long? = null) {
    enum class Phase { RINGING, DIALING, ACTIVE }
}

/**
 * The iPhone's calls from iAP2 CallStateUpdate (0x4155): remote id (0), display name (1), status (2)
 * and call UUID (4). Status: 0 disconnected, 1 sending, 2 ringing, 3 connecting, 4 active, 5 held,
 * 6 disconnecting. Several calls can exist at once (call waiting); the card shows a ringing call
 * first, then a connected (active or held) one, then an outgoing one.
 */
class CarPlayCallState(private val clock: () -> Long = System::currentTimeMillis) {
    private data class Call(val status: Int, val name: String, val activeSince: Long?)

    private val calls = LinkedHashMap<String, Call>()
    private var last: CarPlayCallCard? = null

    /** Returns true when the card changed; read it with [current]. */
    fun accept(frame: Iap2Frame): Boolean {
        if (frame.messageId != CALL_STATE_UPDATE) return false
        val body = runCatching { Iap2BodyReader.of(frame) }.getOrNull() ?: return false
        val status = runCatching { body.optionalU8(STATUS) }.getOrNull() ?: return false
        val remote = runCatching { body.optionalString(REMOTE_ID) }.getOrNull()?.trim().orEmpty()
        val display = runCatching { body.optionalString(DISPLAY_NAME) }.getOrNull()?.trim().orEmpty()
        val id = runCatching { body.optionalString(CALL_UUID) }.getOrNull()?.takeIf { it.isNotBlank() } ?: remote
        if (status == DISCONNECTED || status == DISCONNECTING) {
            calls.remove(id)
        } else {
            val previous = calls[id]
            val connected = status == ACTIVE || status == HELD
            calls[id] = Call(
                status = status,
                name = display.ifEmpty { remote }.ifEmpty { previous?.name.orEmpty() },
                activeSince = previous?.activeSince ?: if (connected) clock() else null,
            )
        }
        val next = card()
        if (next == last) return false
        last = next
        return true
    }

    fun current(): CarPlayCallCard? = last

    /** CarLink: the card itself, for a phone that does not speak iAP2. True when it changed. */
    fun set(card: CarPlayCallCard?): Boolean {
        if (card == last) return false
        calls.clear()
        last = card
        return true
    }

    fun clear() {
        calls.clear()
        last = null
    }

    private fun card(): CarPlayCallCard? {
        calls.values.firstOrNull { it.status == RINGING }?.let { return CarPlayCallCard(CarPlayCallCard.Phase.RINGING, it.name) }
        (calls.values.firstOrNull { it.status == ACTIVE } ?: calls.values.firstOrNull { it.status == HELD })?.let {
            return CarPlayCallCard(CarPlayCallCard.Phase.ACTIVE, it.name, it.activeSince)
        }
        calls.values.firstOrNull { it.status == SENDING || it.status == CONNECTING }?.let {
            return CarPlayCallCard(CarPlayCallCard.Phase.DIALING, it.name)
        }
        return null
    }

    companion object {
        const val CALL_STATE_UPDATE = 0x4155
        private const val REMOTE_ID = 0
        private const val DISPLAY_NAME = 1
        private const val STATUS = 2
        private const val CALL_UUID = 4
        private const val DISCONNECTED = 0
        private const val SENDING = 1
        private const val RINGING = 2
        private const val CONNECTING = 3
        private const val ACTIVE = 4
        private const val HELD = 5
        private const val DISCONNECTING = 6

        /** BYD's call card takes at most 60 bytes of UTF-16LE, like BYD's own CarPlay app sends. */
        const val MAX_NAME_BYTES = 60

        fun nameBytes(name: String): ByteArray {
            // At most cap / 2 code units fit. Start two past that so the loop still checks for
            // a split surrogate at the cut, without recopying the prefix for every character.
            var end = minOf(name.length, MAX_NAME_BYTES / 2 + 2)
            while (name.substring(0, end).toByteArray(Charsets.UTF_16LE).size > MAX_NAME_BYTES) {
                end--
                if (end > 0 && Character.isLowSurrogate(name[end])) end--
            }
            return name.substring(0, end).toByteArray(Charsets.UTF_16LE)
        }
    }
}

/**
 * Optional: shows CarPlay calls on the dashboard and the windshield HUD the way BYD's own CarPlay app does
 * (com.byd.carplay.ui, BinderCarplayServer.CarplayNotifyInstrumentCallState): the instrument's call state, caller
 * and call time, and the car's call state (which also turns the fan down), written through the BYD SDK in this
 * process (CarLink; upstream ran an app_process tool and watcher under the adb shell). The audio system's CarPlay
 * call status is only reset to idle, never set in a call: it switches the amplifier to the stock CarPlay call
 * channel, while BYD's AudioService reclassifies DiPlay's voice stream as music, so callers go silent.
 *
 * A process that dies mid-call leaves the card on the car, so the fact is saved before the first write and the next
 * start ([attach], [sessionStarted]) ends it.
 */
object BydCarPlayCall {
    private const val TAG = "DiPlay-BYD-Call"
    private const val PREFS = "carlink_byd_call"
    private const val KEY_ON_CAR = "on_car"
    private const val INSTRUMENT = 1007
    private const val AUDIO = 1002
    private const val SETTING = 1023
    private const val INSTRUMENT_IN_CALL = 1
    private const val INSTRUMENT_ENDED = 2
    private const val BT_DIALING = 1
    private const val BT_RINGING = 2
    private const val BT_ACTIVE = 3
    private const val BT_IDLE = 5
    private const val AUDIO_IDLE = 1

    private class Feature(val device: Int, val symbol: String)

    private val features = mapOf(
        "audio" to Feature(AUDIO, "Audio.AUDIO_CARPLAY_CALL_STATUS"),
        "car" to Feature(SETTING, "SET_CALL_STATE_SET"),
        "bt" to Feature(SETTING, "SET_CMD_BTCALL_STATE_SET"),
        "state" to Feature(INSTRUMENT, "INSTRUMENT_CALL_STATE_SET"),
    )

    @Volatile internal var car: BydInstrumentApi = BydInstrument // CarLink
    private val writer = Executors.newSingleThreadScheduledExecutor { Thread(it, "diplay-carplay-call").apply { isDaemon = true } }
    private val state = CarPlayCallState()
    @Volatile private var context: Context? = null
    private var shown: CarPlayCallCard? = null // writer thread
    private var cleanupPending = false // writer thread; no fresh call mutation until the car's call state is ended
    private var timer: ScheduledFuture<*>? = null // writer thread; the running call's time
    private var retry: ScheduledFuture<*>? = null // one bounded retry for an unchanged call
    private var retryCard: CarPlayCallCard? = null
    private var retryUsed = false

    fun attach(appContext: Context) {
        context = appContext.applicationContext
        PhoneAudioRoute.attach(appContext)
        endStale()
    }

    /** A CarPlay session started: end a call an earlier process left on the car. */
    fun sessionStarted() = endStale()

    private fun endStale() {
        val app = context ?: return
        writer.execute { if (current() == null) apply(app, null) }
    }

    /** CarLink: when the iPhone's last call ended; 0 before any. */
    @Volatile internal var endedAt = 0L
        private set

    /** The current call, followed even while the setting is off so the wheel's call keys can act on it. */
    fun current(): CarPlayCallCard? = synchronized(state) { state.current() }

    fun onFrame(frame: Iap2Frame) {
        val card = synchronized(state) {
            if (!state.accept(frame)) return
            state.current()
        }
        if (card == null) endedAt = android.os.SystemClock.elapsedRealtime() // CarLink
        Log.i(TAG, "CarPlay call ${card?.phase ?: "ended"}")
        PhoneAudioRoute.carPlayCall(card != null)
        val app = context ?: return
        if (BydOutputSettings.carPlayCalls(app)) writer.execute { apply(app, card) }
    }

    /** CarLink: the call of a phone that does not speak iAP2 (Android Auto); its sound is not CarPlay's, so no [PhoneAudioRoute]. */
    fun onHostCall(card: CarPlayCallCard?) {
        val app = context ?: return
        synchronized(state) { if (!state.set(card)) return }
        Log.i(TAG, "phone call ${card?.phase ?: "ended"}")
        if (BydOutputSettings.carPlayCalls(app)) writer.execute { apply(app, card) }
    }

    /** The setting changed: show the current call now, or end the one DiPlay showed. */
    fun settingChanged(enabled: Boolean) {
        val app = context ?: return
        val card = if (enabled) current() else null
        writer.execute {
            resetRetry(card)
            apply(app, card)
        }
    }

    /** The session ended: forget the calls and end the one DiPlay showed. */
    fun end() {
        PhoneAudioRoute.carPlayCall(false)
        synchronized(state) { state.clear() }
        val app = context ?: return
        writer.execute { resetRetry(null); apply(app, null) }
    }

    private fun resetRetry(card: CarPlayCallCard?) {
        retry?.cancel(false)
        retry = null
        retryCard = card
        retryUsed = false
    }

    private fun apply(app: Context, wanted: CarPlayCallCard?) {
        if (wanted != null && !BydOutputSettings.carPlayCalls(app)) return
        // Only the newest state matters; older queued ones are skipped.
        if (wanted != current() && !(wanted == null && !BydOutputSettings.carPlayCalls(app))) return
        if (retryCard != wanted) resetRetry(wanted)
        if (wanted == shown && !cleanupPending && !(wanted == null && onCar(app))) return
        stopTimer()
        if (!car.available()) return
        if (wanted == null || cleanupPending) {
            if (onCar(app)) {
                if (!endOnCar()) {
                    cleanupPending = true
                    scheduleRetry(app, wanted)
                    return
                }
                prefs(app).edit().putBoolean(KEY_ON_CAR, false).apply()
            }
            shown = null
            cleanupPending = false
            if (wanted == null) return
        }
        // Saved before the first write: a process killed in between must still end it later.
        prefs(app).edit().putBoolean(KEY_ON_CAR, true).commit()
        if (write(wanted)) {
            shown = wanted
            startTimer(wanted)
        } else {
            shown = null
            cleanupPending = true
            scheduleRetry(app, wanted)
        }
    }

    private fun scheduleRetry(app: Context, wanted: CarPlayCallCard?) {
        if (retryUsed || retry?.isDone == false) return
        retryUsed = true
        retry = writer.schedule({
            retry = null
            // One retry covers an unchanged card (onFrame deliberately deduplicates it).
            // Later state/setting events retain the ordinary retry path; no endless timer.
            if (wanted == null || (BydOutputSettings.carPlayCalls(app) && current() == wanted)) apply(app, wanted)
        }, 1, TimeUnit.SECONDS)
    }

    private fun write(card: CarPlayCallCard): Boolean {
        val bt = when (card.phase) {
            CarPlayCallCard.Phase.RINGING -> BT_RINGING
            CarPlayCallCard.Phase.DIALING -> BT_DIALING
            CarPlayCallCard.Phase.ACTIVE -> BT_ACTIVE
        }
        val writes = listOf(
            CarPlayCallWrite("car", 1, 0),
            CarPlayCallWrite("bt", bt, BT_IDLE),
            CarPlayCallWrite("state", INSTRUMENT_IN_CALL, INSTRUMENT_ENDED),
        )
        val accepted = CarPlayCallWrites.apply(
            writes,
            write = { step, value, _ -> set(step.label, value) },
            name = {
                val id = car.fid("INSTRUMENT_CALL_INFO_SET")
                if (id == null) CarPlayCallWrites.Result.MISSING
                else result("name", car.setInfo(INSTRUMENT, id, CarPlayCallState.nameBytes(card.name)))
            },
        )
        if (!accepted) Log.w(TAG, "the car refused a call write; compensation attempted and cleanup remains pending")
        return accepted
    }

    private fun endOnCar(): Boolean {
        val results = listOf(set("car", 0), set("bt", BT_IDLE), set("state", INSTRUMENT_ENDED), set("audio", AUDIO_IDLE))
        // Every idle value is still attempted; a refused one keeps the end pending so it is retried.
        return CarPlayCallWrites.Result.REFUSED !in results
    }

    private fun set(label: String, value: Int): CarPlayCallWrites.Result {
        val feature = features.getValue(label)
        val id = car.fid(feature.symbol) ?: return CarPlayCallWrites.Result.MISSING
        return result(label, car.setState(feature.device, id, value))
    }

    private fun result(label: String, code: Int?): CarPlayCallWrites.Result {
        if (code == 0) return CarPlayCallWrites.Result.DONE
        Log.w(TAG, "call write not accepted: $label=${code ?: "none"}")
        return CarPlayCallWrites.Result.REFUSED
    }

    private fun startTimer(card: CarPlayCallCard) {
        val since = card.activeSinceMillis ?: return
        if (card.phase != CarPlayCallCard.Phase.ACTIVE) return
        timer = writer.scheduleWithFixedDelay({
            val seconds = ((System.currentTimeMillis() - since) / 1000).coerceIn(0, 99L * 3600 + 3599)
            time("INSTRUMENT_CALL_TIME_HOUR_SET", seconds / 3600)
            time("INSTRUMENT_CALL_TIME_MINUTE_SET", seconds / 60 % 60)
            time("INSTRUMENT_CALL_TIME_SECOND_SET", seconds % 60)
        }, 0, 1, TimeUnit.SECONDS)
    }

    private fun time(symbol: String, value: Long) {
        car.fid(symbol)?.let { car.setState(INSTRUMENT, it, value.toInt()) }
    }

    private fun stopTimer() {
        timer?.cancel(false)
        timer = null
    }

    private fun onCar(app: Context) = prefs(app).getBoolean(KEY_ON_CAR, false)

    private fun prefs(app: Context) = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
