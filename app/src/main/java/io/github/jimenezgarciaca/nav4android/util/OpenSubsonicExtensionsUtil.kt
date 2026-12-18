package io.github.jimenezgarciaca.nav4android.util

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import io.github.jimenezgarciaca.nav4android.subsonic.models.OpenSubsonicExtension

object OpenSubsonicExtensionsUtil {
    private fun getOpenSubsonicExtensions(): List<OpenSubsonicExtension>? {
        val json = Preferences.getOpenSubsonicExtensions()
        if (!Preferences.isOpenSubsonic() || json == null) return null
        return Gson().fromJson(json, object : TypeToken<List<OpenSubsonicExtension>>() {}.type)
    }

    private fun getOpenSubsonicExtension(extensionName: String): OpenSubsonicExtension? =
        getOpenSubsonicExtensions()?.firstOrNull { it.name == extensionName }

    @JvmStatic
    fun isTranscodeOffsetExtensionAvailable(): Boolean = getOpenSubsonicExtension("transcodeOffset") != null

    @JvmStatic
    fun isFormPostExtensionAvailable(): Boolean = getOpenSubsonicExtension("formPost") != null
}
