package com.carlink.byd

/**
 * The reads and writes of [BydCar], as an interface so a caller can take a fake in its unit tests
 * (`car: BydCarApi = BydCar`). Each returns null when the SDK is missing, refused the call or gave no value.
 */
interface BydCarApi {
    fun getInt(device: Int, fid: Int): Int?
    fun getFloat(device: Int, fid: Int): Float?
    fun getBuffer(device: Int, fid: Int): ByteArray?
    fun setInt(device: Int, fid: Int, value: Int): Int?
    fun setIntArray(device: Int, fids: IntArray, values: IntArray): Int?
    fun setBuffer(device: Int, fid: Int, value: ByteArray): Int?

    /** A feature id by its SDK name (`Statistic.STATISTIC_BATTERY_HEALTHY_INDEX`); null when this firmware lacks it. */
    fun fid(symbol: String): Int?

    /** A device type by its SDK name (`STATISTIC`); null when this firmware lacks it. */
    fun deviceType(name: String): Int?
}
