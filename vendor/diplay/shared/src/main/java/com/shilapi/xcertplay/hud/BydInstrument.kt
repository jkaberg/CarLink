package com.shilapi.xcertplay.hud

import com.carlink.byd.BydCar

/**
 * CarLink: the SDK's instrument device, whose setMediaState and setMediaInfo write any device's feature, as BYD's
 * media controller and CarPlay app do. In this process, blocking: call off the main thread. Null or false without
 * the SDK; BydCar logs why.
 */
internal interface BydInstrumentApi {
    fun available(): Boolean
    fun fid(symbol: String): Int?
    fun setState(device: Int, fid: Int, value: Int): Int?
    fun setInfo(device: Int, fid: Int, value: ByteArray): Int?
}

internal object BydInstrument : BydInstrumentApi {
    private const val DEVICE_CLASS = "instrument.BYDAutoInstrumentDevice"

    override fun available(): Boolean = BydCar.device(DEVICE_CLASS) != null

    override fun fid(symbol: String): Int? = BydCar.fid(symbol)

    override fun setState(device: Int, fid: Int, value: Int): Int? = write("setMediaState", device, fid, value)

    override fun setInfo(device: Int, fid: Int, value: ByteArray): Int? = write("setMediaInfo", device, fid, value)

    private fun write(method: String, device: Int, fid: Int, value: Any): Int? {
        val instrument = BydCar.device(DEVICE_CLASS) ?: return null
        return BydCar.invokeOn(instrument, method, device, fid, value) as? Int
    }
}
