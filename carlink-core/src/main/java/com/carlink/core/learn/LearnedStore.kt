package com.carlink.core.learn

import android.content.SharedPreferences

/** Small key to string memory behind the picture and audio ladders: SharedPreferences in the app, a map in tests. */
interface LearnedStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
    fun keys(): Set<String>
    fun clear()
}

class MemoryLearnedStore : LearnedStore {
    private val map = LinkedHashMap<String, String>()
    @Synchronized override fun get(key: String): String? = map[key]
    @Synchronized override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
    @Synchronized override fun keys(): Set<String> = map.keys.toSet()
    @Synchronized override fun clear() = map.clear()
}

/** Reads come from the cached prefs; writes are `apply()`, never `commit()`. */
class PrefsLearnedStore(private val prefs: SharedPreferences) : LearnedStore {
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
    override fun keys(): Set<String> = prefs.all.keys.toSet()
    override fun clear() { prefs.edit().clear().apply() }

    companion object { const val FILE = "carlink_learned" }
}
