package io.github.jimenezgarciaca.nav4android.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import io.github.jimenezgarciaca.nav4android.R
import org.xmlpull.v1.XmlPullParser
import java.util.Locale

object UIUtil {
    /** Abre en el navegador un enlace que llega del servidor, solo si es http o https. */
    @JvmStatic
    fun openServerLink(context: Context, url: String?) {
        val uri = Uri.parse(url?.trim() ?: return)
        val scheme = uri.scheme
        if (!"http".equals(scheme, ignoreCase = true) && !"https".equals(scheme, ignoreCase = true)) return
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            Log.w("UIUtil", "Sin aplicación para abrir el enlace")
        }
    }

    /** Idiomas del ajuste: «Predeterminado del sistema» y después los de locale_config, por nombre. */
    @JvmStatic
    fun getLangPreferenceDropdownEntries(context: Context): Map<String, String> {
        val tags = ArrayList<String>()
        val xpp = context.resources.getXml(R.xml.locale_config)
        try {
            while (xpp.eventType != XmlPullParser.END_DOCUMENT) {
                if (xpp.eventType == XmlPullParser.START_TAG && xpp.name == "locale" &&
                    xpp.attributeCount > 0 && xpp.getAttributeName(0) == "name") {
                    tags.add(xpp.getAttributeValue(0))
                }
                xpp.next()
            }
        } catch (e: Exception) {
            Log.w("UIUtil", "No se pudo leer locale_config", e)
        }
        val entries = tags.map { Locale.forLanguageTag(it) }
            .map { Util.toPascalCase(it.displayName).orEmpty() to it.toLanguageTag() }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.first })
        return linkedMapOf(context.getString(R.string.settings_system_language) to "default").apply { putAll(entries.toMap()) }
    }
}
