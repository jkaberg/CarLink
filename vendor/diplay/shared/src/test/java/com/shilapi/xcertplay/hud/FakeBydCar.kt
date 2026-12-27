package com.shilapi.xcertplay.hud

import com.carlink.byd.BydCarApi

/** CarLink: a car that answers the feature ids it is given; a missing id is no answer. */
internal class FakeBydCar(
    val ints: Map<Int, Int> = emptyMap(),
    val floats: Map<Int, Float> = emptyMap(),
    val names: Map<String, Int> = emptyMap(),
) : BydCarApi {
    val reads = mutableListOf<Pair<Int, Int>>()
    override fun getInt(device: Int, fid: Int): Int? = ints[fid].also { reads += device to fid }
    override fun getFloat(device: Int, fid: Int): Float? = floats[fid].also { reads += device to fid }
    override fun getBuffer(device: Int, fid: Int): ByteArray? = null
    override fun setInt(device: Int, fid: Int, value: Int): Int? = null
    override fun setIntArray(device: Int, fids: IntArray, values: IntArray): Int? = null
    override fun setBuffer(device: Int, fid: Int, value: ByteArray): Int? = null
    override fun fid(symbol: String): Int? = names[symbol]
    override fun deviceType(name: String): Int? = null
}
