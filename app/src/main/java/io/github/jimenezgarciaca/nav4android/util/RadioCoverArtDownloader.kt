package io.github.jimenezgarciaca.nav4android.util

import android.net.Uri
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.bumptech.glide.Glide
import com.bumptech.glide.RequestBuilder
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.signature.ObjectKey
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.glide.CustomGlideRequest
import io.github.jimenezgarciaca.nav4android.subsonic.utils.StringUtil
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

object RadioCoverArtDownloader {
    private const val TAG = "RadioCoverArtDownloader"
    private const val COVER_DIR = "radio_covers"
    private val executor: ExecutorService = Executors.newFixedThreadPool(2)

    /** Una carátula mayor no es una carátula: se descarta en vez de llenar el almacenamiento. */
    private const val MAX_COVER_BYTES = 10L * 1024 * 1024

    /** Identificadores que ya son un nombre de fichero seguro (los de siempre: UUID, local_UUID). */
    private val SAFE_NAME = Regex("[A-Za-z0-9_-]{1,100}")

    @JvmStatic
    fun getCoverDir(): File {
        val dir = File(App.getContext().filesDir, COVER_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    @JvmStatic
    fun getLocalCoverFile(stationId: String?): File = File(getCoverDir(), coverFileName(stationId))

    /**
     * Nombre del fichero de la carátula de una emisora. El identificador lo manda el servidor:
     * usado tal cual, uno como "../shared_prefs/…" escribía (y al cerrar sesión borraba) ficheros
     * de la aplicación fuera de esta carpeta. Los identificadores seguros conservan su nombre, así
     * que las carátulas ya guardadas siguen valiendo; el resto se sustituye por su SHA-256.
     */
    @VisibleForTesting
    @JvmStatic
    fun coverFileName(stationId: String?): String {
        if (stationId != null && SAFE_NAME.matches(stationId)) return stationId
        return "h_" + sha256Hex(stationId ?: "")
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /**
     * Copia [input] a [target] pasando por un temporal de la misma carpeta, con límite de tamaño:
     * una descarga cortada o demasiado grande no deja una carátula a medias.
     */
    @Throws(IOException::class)
    private fun writeCover(input: InputStream, target: File) {
        val tmp = File(target.parentFile, target.name + ".part")
        var total = 0L
        try {
            FileOutputStream(tmp).use { out ->
                val buffer = ByteArray(8192)
                while (true) {
                    val bytesRead = input.read(buffer)
                    if (bytesRead == -1) break
                    total += bytesRead
                    if (total > MAX_COVER_BYTES) throw IOException("Carátula de más de $MAX_COVER_BYTES bytes")
                    out.write(buffer, 0, bytesRead)
                }
            }
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IOException("No se pudo guardar la carátula")
        }
    }

    // Cache-bust Glide by the cover file's mtime so an edited cover (written to the same path)
    // is reloaded instead of served stale from cache. No-op for non-file uris (server covers).
    @JvmStatic
    fun <T> applyLocalFileSignature(request: RequestBuilder<T>, uri: Uri?): RequestBuilder<T> {
        val path = uri?.path
        if (uri != null && "file" == uri.scheme && path != null) {
            return request.signature(ObjectKey(File(path).lastModified()))
        }
        return request
    }

    @JvmStatic
    fun downloadCoverArt(stationId: String?, coverArtUrl: String?) {
        if (coverArtUrl.isNullOrEmpty()) return
        executor.execute {
            try {
                val targetFile = getLocalCoverFile(stationId)
                val urlString = resolveCoverArtUrl(coverArtUrl) ?: return@execute
                if (urlString.contains("/rest/getCoverArt")) {
                    downloadViaGlide(urlString, targetFile)
                } else {
                    downloadDirect(urlString, targetFile)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to download cover art for station $stationId", e)
            }
        }
    }

    private fun resolveCoverArtUrl(coverArtUrl: String): String? {
        if (coverArtUrl.startsWith("http://") || coverArtUrl.startsWith("https://")) return coverArtUrl
        return CustomGlideRequest.createUrl(coverArtUrl, Preferences.getImageSize())
    }

    private fun downloadDirect(urlString: String, targetFile: File): Boolean {
        var connection: HttpURLConnection? = null
        try {
            connection = URL(urlString).openConnection() as HttpURLConnection
            connection.connectTimeout = 15000
            connection.readTimeout = 15000
            connection.instanceFollowRedirects = true

            val responseCode = connection.responseCode
            if (responseCode != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "HTTP $responseCode downloading cover from " + StringUtil.redactCredentials(urlString))
                return false
            }
            if (connection.contentLengthLong > MAX_COVER_BYTES) {
                Log.w(TAG, "Cover too large: " + StringUtil.redactCredentials(urlString))
                return false
            }
            connection.inputStream.use { writeCover(it, targetFile) }
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download cover from " + StringUtil.redactCredentials(urlString), e)
            return false
        } finally {
            connection?.disconnect()
        }
    }

    private fun downloadViaGlide(urlString: String, targetFile: File): Boolean {
        return try {
            val cachedFile: File? = Glide.with(App.getContext())
                .asFile()
                .load(urlString)
                .diskCacheStrategy(DiskCacheStrategy.DATA)
                .submit()
                .get()
            if (cachedFile != null && cachedFile.exists()) {
                FileInputStream(cachedFile).use { writeCover(it, targetFile) }
                true
            } else {
                false
            }
        } catch (e: Exception) {
            // La dirección lleva las credenciales del servidor: se tachan antes de registrarla.
            Log.e(TAG, "Failed to download cover via Glide from " + StringUtil.redactCredentials(urlString), e)
            false
        }
    }

    @JvmStatic
    fun deleteCoverArt(stationId: String?) {
        executor.execute {
            val file = getLocalCoverFile(stationId)
            if (file.exists()) file.delete()
        }
    }
}
