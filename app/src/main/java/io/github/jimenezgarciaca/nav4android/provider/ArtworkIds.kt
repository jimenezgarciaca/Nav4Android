package io.github.jimenezgarciaca.nav4android.provider

import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Comprobaciones del proveedor de carátulas que no dependen de Android, separadas para poder
 * probarlas. El proveedor está exportado: el identificador que recibe no es de fiar.
 */
object ArtworkIds {
    /**
     * False para un identificador vacío o con "/" o "..": getLastPathSegment decodifica %2F, y sin
     * esto otra aplicación podía leer cualquier fichero privado ("rl_..%2Fshared_prefs%2F...").
     */
    @JvmStatic
    fun isAcceptable(id: String?): Boolean =
        !id.isNullOrEmpty() && !id.contains("/") && !id.contains("..")

    /** True si [file], resueltos los enlaces y los "..", queda dentro de [dir]. */
    @JvmStatic
    fun isInside(file: File, dir: File): Boolean = try {
        file.canonicalPath.startsWith(dir.canonicalPath + File.separator)
    } catch (e: IOException) {
        false
    }

    /**
     * Separa un identificador firmado "valor.firma". Null si no tiene firma. La firma va detrás del
     * último punto: el valor es Base64 URL, que no lleva puntos.
     */
    @JvmStatic
    fun split(signedId: String): Pair<String, String>? {
        val dot = signedId.lastIndexOf('.')
        if (dot <= 0) return null
        return signedId.substring(0, dot) to signedId.substring(dot + 1)
    }

    /** True si [signature] es la firma de [value]. Comparación en tiempo constante. */
    @JvmStatic
    fun hasValidSignature(value: String, signature: String, sign: (String) -> String): Boolean =
        MessageDigest.isEqual(sign(value).toByteArray(Charsets.UTF_8), signature.toByteArray(Charsets.UTF_8))

    /** El esquema de una dirección, como lo lee Uri.getScheme: lo que hay antes del primer ":". */
    @JvmStatic
    fun schemeOf(url: String): String? {
        val colon = url.indexOf(':')
        return if (colon < 0) null else url.substring(0, colon)
    }

    /** Solo http(s) y con extensión de imagen: la carátula externa de una emisora. */
    @JvmStatic
    fun isAllowedRadioUrl(url: String): Boolean {
        val scheme = schemeOf(url)
        return (scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true)) &&
            MusicUtil.isImageUrl(url)
    }
}
