package com.shilapi.xcertplay.hud

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.IInterface
import android.os.Parcel
import java.lang.reflect.Proxy

/**
 * CarLink: in the shell helper, while a phone's picture is in front. BYD's window manager opens its phone app
 * on the wheel's answer button (PhoneWindowManager.handleDialAnswerAction, DiLink 3); as the system's activity
 * controller, what `am monitor` uses, the helper turns exactly that start down. Every other start passes, also
 * the same app opened from its icon. The system waits for the answer, so it is given at once and without calls
 * back; it drops the controller by itself when this process dies.
 */
internal class BydPhoneAppGate {
    private var on = false

    /** Never throws: without it the phone app opens as before. */
    fun set(wanted: Boolean) {
        if (wanted == on) return
        runCatching { register(if (wanted) controller else null) }
            .onSuccess { on = wanted }
            .onFailure { println("gate=ERR ${it.javaClass.simpleName}") }
    }

    private val controller: Any by lazy @SuppressLint("PrivateApi") {
        val type = Class.forName(DESCRIPTOR)
        val stub = Class.forName("$DESCRIPTOR\$Stub")
        fun code(name: String) = stub.getDeclaredField("TRANSACTION_$name").apply { isAccessible = true }.getInt(null)
        val binder = Answers(code("activityStarting"), code("activityResuming"), code("appCrashed"),
            code("appEarlyNotResponding"), code("appNotResponding"), code("systemNotResponding"))
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
            if (method.name == "asBinder") binder else null
        }.also { binder.attachInterface(it as IInterface, DESCRIPTOR) }
    }

    @SuppressLint("PrivateApi")
    private fun register(value: Any?) {
        val manager = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
        Class.forName("android.app.IActivityManager")
            .getMethod("setActivityController", Class.forName(DESCRIPTOR), Boolean::class.javaPrimitiveType)
            .invoke(manager, value, false)
    }

    private class Answers(
        private val starting: Int, private val resuming: Int, private val crashed: Int,
        private val earlyAnr: Int, private val anr: Int, private val systemAnr: Int,
    ) : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == IBinder.INTERFACE_TRANSACTION) return super.onTransact(code, data, reply, flags)
            val answer = when (code) {
                starting -> {
                    val refused = runCatching {
                        data.enforceInterface(DESCRIPTOR)
                        val intent = if (data.readInt() != 0) Intent.CREATOR.createFromParcel(data) else null
                        intent?.component?.let { refuses(it.packageName, it.className, intent.action, intent.categories) } == true
                    }.getOrDefault(false)
                    if (refused) 0 else 1
                }
                resuming, crashed -> 1 // go on as usual
                earlyAnr, anr -> 0 // the usual dialog
                systemAnr -> -1 // the usual restart
                else -> return super.onTransact(code, data, reply, flags)
            }
            reply?.writeNoException()
            reply?.writeInt(answer)
            return true
        }
    }

    companion object {
        private const val DESCRIPTOR = "android.app.IActivityController"

        /** The button's start names the screen and nothing else; an icon's carries MAIN and LAUNCHER. */
        internal fun refuses(pkg: String, cls: String, action: String?, categories: Set<String>?): Boolean =
            pkg == BydCarCallScreen.PACKAGE && cls == "com.byd.bluetoothcall.BluetoothCallActivity" &&
                action == null && categories.isNullOrEmpty()
    }
}
