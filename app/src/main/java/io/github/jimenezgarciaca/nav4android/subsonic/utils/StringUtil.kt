package io.github.jimenezgarciaca.nav4android.subsonic.utils

import java.security.MessageDigest
import java.security.NoSuchAlgorithmException

object StringUtil {
    // Parámetros de la API de Subsonic que identifican o autentican al usuario.
    private val CREDENTIAL_PARAMS = setOf("u", "p", "t", "s")
    private val CREDENTIAL_PATTERN = Regex("([?&](?:u|p|t|s)=)[^&#\\s]*")

    @JvmStatic
    fun tokenize(s: String): String {
        return try {
            val digest = MessageDigest.getInstance("MD5")
            digest.update(s.toByteArray())
            digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        } catch (e: NoSuchAlgorithmException) {
            e.printStackTrace()
            ""
        }
    }

    /** Texto apto para el registro: tacha los valores de u, p, t y s de las direcciones que contenga. */
    @JvmStatic
    fun redactCredentials(text: CharSequence?): String? {
        if (text == null) return null
        return CREDENTIAL_PATTERN.replace(text, "$1***")
    }

    /**
     * La dirección sin u, p, t ni s. El token y la sal cambian en cada inicio de sesión, así que una
     * clave de caché que los incluya deja de servir al volver a entrar.
     */
    @JvmStatic
    fun withoutCredentials(url: String?): String? {
        if (url == null) return null
        val query = url.indexOf('?')
        if (query < 0) return url
        val fragment = url.indexOf('#', query)
        val params = if (fragment < 0) url.substring(query + 1) else url.substring(query + 1, fragment)

        val kept = StringBuilder()
        for (param in params.split("&")) {
            if (param.isEmpty()) continue
            val equals = param.indexOf('=')
            val name = if (equals < 0) param else param.substring(0, equals)
            if (name in CREDENTIAL_PARAMS) continue
            if (kept.isNotEmpty()) kept.append('&')
            kept.append(param)
        }

        val result = StringBuilder(url.substring(0, query))
        if (kept.isNotEmpty()) result.append('?').append(kept)
        if (fragment >= 0) result.append(url.substring(fragment))
        return result.toString()
    }
}
