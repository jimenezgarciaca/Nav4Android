package io.github.jimenezgarciaca.nav4android.util

import android.content.SharedPreferences
import io.github.jimenezgarciaca.nav4android.App
import org.json.JSONException
import org.json.JSONObject

object ExternalDownloadMetadataStore {
    private const val PREF_KEY = "external_download_metadata"

    private fun preferences(): SharedPreferences = App.getInstance().preferences

    private fun readAll(): JSONObject {
        val raw = preferences().getString(PREF_KEY, "{}")
        return try {
            JSONObject(raw ?: "{}")
        } catch (e: JSONException) {
            JSONObject()
        }
    }

    private fun writeAll(json: JSONObject) {
        preferences().edit().putString(PREF_KEY, json.toString()).apply()
    }

    @JvmStatic
    @Synchronized
    fun clear() {
        writeAll(JSONObject())
    }

    @JvmStatic
    @Synchronized
    fun recordSize(key: String?, size: Long) {
        if (key == null || size <= 0) return
        val json = readAll()
        try {
            json.put(key, size)
        } catch (ignored: JSONException) {
        }
        writeAll(json)
    }

    @JvmStatic
    @Synchronized
    fun remove(key: String?) {
        if (key == null) return
        val json = readAll()
        json.remove(key)
        writeAll(json)
    }

    @JvmStatic
    @Synchronized
    fun getSize(key: String?): Long? {
        if (key == null) return null
        val json = readAll()
        if (!json.has(key)) return null
        val size = json.optLong(key, -1L)
        return if (size > 0) size else null
    }

    @JvmStatic
    @Synchronized
    fun snapshot(): Map<String, Long> {
        val json = readAll()
        if (json.length() == 0) return emptyMap()
        val sizes = HashMap<String, Long>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val size = json.optLong(key, -1L)
            if (size > 0) sizes[key] = size
        }
        return sizes
    }
}
