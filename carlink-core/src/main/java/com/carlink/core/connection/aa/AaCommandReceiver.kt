package com.carlink.core.connection.aa

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import com.carlink.core.settings.VehicleProfile
import java.util.concurrent.Executors

/**
 * Runs in the ":aa" process (declared in the manifest, so a command starts the process). Commands
 * run one at a time on one background thread, so a stop never interleaves with a start.
 */
class AaCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AaProtocol.ACTION_COMMAND) return
        val command = intent.getStringExtra(AaProtocol.EXTRA_COMMAND) ?: return
        val app = context.applicationContext
        // EV routing (#115): a reading must not wait behind a USB start on the command queue, and
        // the session's EV capability must be set before its service discovery.
        when {
            command == AaProtocol.COMMAND_BATTERY -> return AaVehicleEnergy.onReading(intent)
            command == AaProtocol.COMMAND_MOTION -> return AaVehicleMotion.onReading(intent)
            command == AaProtocol.COMMAND_PROGRESS -> return AaEngineHooks.onStep(intent.getIntExtra(AaProtocol.EXTRA_STEP, 1),
                intent.getLongExtra(AaProtocol.EXTRA_STEP_AT, android.os.SystemClock.uptimeMillis()))
            command.startsWith("start") -> { AaEngineHooks.onStep(1, android.os.SystemClock.uptimeMillis()); AaVehicleEnergy.configure(intent); AaVehicleMotion.configure(intent) }
            command == AaProtocol.COMMAND_STOP -> { AaVehicleEnergy.clear(); AaVehicleMotion.clear() }
        }
        Log.i(TAG, "command=$command")
        // Stamped on arrival, not when it runs: a stop that arrives while this waits in the queue makes it stale.
        val monitor = AaEngineMonitor.shared
        val epoch = if (command == AaProtocol.COMMAND_STOP) monitor.noteStopRequested()
            else intent.getLongExtra(AaProtocol.EXTRA_EPOCH, monitor.stopEpoch)
        val pending = goAsync()
        executor.execute {
            try {
                if (monitor.stopEpoch != epoch && command in CANCELLABLE) {
                    Log.i(TAG, "command=$command dropped: a stop arrived after it was issued")
                    return@execute
                }
                run(app, command, intent, epoch)
            } catch (e: Exception) {
                Log.e(TAG, "command $command failed: ${e.javaClass.simpleName}: ${e.message}", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun run(app: Context, command: String, intent: Intent, epoch: Long) {
        val handler = handler(app, epoch.takeIf { command in CANCELLABLE }) // a stop is never cut short by a later stop
        val profile = intent.getStringExtra(AaProtocol.EXTRA_VEHICLE_PROFILE)
            ?.let { runCatching { VehicleProfile.valueOf(it) }.getOrNull() } ?: VehicleProfile.GENERIC
        val address = intent.getStringExtra(AaProtocol.EXTRA_ADDRESS)
        if (command.startsWith("start")) {
            // The `PERF ttff` origin: when the host decided to start, not when this command ran.
            com.andrerinas.openheadunit.aap.TtffMarks.begin(intent.getLongExtra(AaProtocol.EXTRA_TTFF_T0, 0L),
                intent.getStringExtra(AaProtocol.EXTRA_TTFF_TRIGGER).orEmpty(),
                if (command == AaProtocol.COMMAND_START_USB) "usb" else "wireless", intent.getStringExtra(AaProtocol.EXTRA_TTFF_PATH))
            AaEngineHooks.phoneName = intent.getStringExtra(AaProtocol.EXTRA_PHONE_NAME)
            AaEngineHooks.phones = intent.getStringArrayExtra(AaProtocol.EXTRA_PHONES).orEmpty().mapNotNull(com.carlink.core.connection.PhoneCard::decode)
            val byd = profile == VehicleProfile.BYD_DILINK
            if (byd) AaCallKeys.start(app) else AaCallKeys.stop()
            AaEngineHooks.dashboard(intent.getBooleanExtra(AaProtocol.EXTRA_DASHBOARD, false), callKeys = byd)
            AaEngineHooks.refreshScreen(app)
            AaEngineHooks.refreshStream(app)
            AaEngineHooks.refreshExperiments(app)
        }
        when (command) {
            AaProtocol.COMMAND_START_WIRELESS -> handler.startWireless(address, profile)
            AaProtocol.COMMAND_START_USB -> handler.startUsb(usbDevice(intent), address, profile)
            AaProtocol.COMMAND_START_SELF -> handler.startSelf(profile)
            AaProtocol.COMMAND_POKE -> address?.let { handler.poke(it) }
            AaProtocol.COMMAND_LINK_UP -> address?.let { handler.linkUp(it) }
            AaProtocol.COMMAND_RESWITCH_USB -> handler.reswitchStaleAccessory()
            AaProtocol.COMMAND_STOP -> handler.stop(intent.getLongExtra(AaProtocol.EXTRA_TOKEN, 0L),
                intent.getBooleanExtra(AaProtocol.EXTRA_KEEP_GROUP, false), intent.getLongExtra(AaProtocol.EXTRA_GRACE_MILLIS, 0L),
                restart = intent.getBooleanExtra(AaProtocol.EXTRA_RESTART, false))
            AaProtocol.COMMAND_REPORT -> AaEngineHooks.report(app)
            AaProtocol.COMMAND_VOICE -> com.andrerinas.openheadunit.App.provide(app).commManager.sendToggleVoiceAssistant()
            AaProtocol.COMMAND_SET_SIZE -> AaEngineHooks.setSize(app, intent.getIntExtra(AaProtocol.EXTRA_SIZE_PERCENT, 100))
            AaProtocol.COMMAND_USB_PERMISSION ->
                handler.onUsbPermission(usbDevice(intent), intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
        }
    }

    private fun usbDevice(intent: Intent): UsbDevice? {
        val key = if (intent.hasExtra(AaProtocol.EXTRA_USB_DEVICE)) AaProtocol.EXTRA_USB_DEVICE else UsbManager.EXTRA_DEVICE
        return if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(key, UsbDevice::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(key)
    }

    companion object {
        private const val TAG = "CarLink-AA2"
        private val executor = Executors.newSingleThreadExecutor { Thread(it, "carlink-aa2-commands") }
        private val graceTimer = Executors.newSingleThreadScheduledExecutor { Thread(it, "carlink-aa2-grace").apply { isDaemon = true } }

        /** Commands that start or continue a session; a stop issued after them makes them stale. */
        private val CANCELLABLE = setOf(AaProtocol.COMMAND_START_WIRELESS, AaProtocol.COMMAND_START_USB, AaProtocol.COMMAND_START_SELF,
            AaProtocol.COMMAND_POKE, AaProtocol.COMMAND_LINK_UP, AaProtocol.COMMAND_RESWITCH_USB, AaProtocol.COMMAND_USB_PERMISSION)

        private fun handler(app: Context, epoch: Long? = null): AaCommandHandler = AaCommandHandler(
            engine = DiAutoEngineAccess(app),
            monitor = AaEngineMonitor.shared,
            emit = { kind, detail -> AaEngineHooks.sendEvent(app, kind, detail) },
            ack = { token, serviceStopped, groupReleased ->
                app.sendBroadcast(Intent(AaProtocol.ACTION_STOPPED).setPackage(app.packageName)
                    .putExtra(AaProtocol.EXTRA_TOKEN, token)
                    .putExtra(AaProtocol.EXTRA_SERVICE_STOPPED, serviceStopped)
                    .apply { if (groupReleased != null) putExtra(AaProtocol.EXTRA_GROUP_RELEASED, groupReleased) })
            },
            report = { AaEngineHooks.report(app) },
            scheduleRelease = { generation, delayMillis ->
                graceTimer.schedule(Runnable {
                    executor.execute { runCatching { handler(app).releaseKeptGroup("grace expired", generation) } }
                }, delayMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
            },
            cancelled = { epoch != null && AaEngineMonitor.shared.stopEpoch != epoch },
        )
    }
}
