package io.github.jimenezgarciaca.nav4android.provider

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.UriMatcher
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.signature.ObjectKey
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.BuildConfig
import io.github.jimenezgarciaca.nav4android.glide.CustomGlideRequest
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.util.RadioCoverArtDownloader
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class AlbumArtContentProvider : ContentProvider() {
    private var executor: ExecutorService? = null

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val context = context
        val albumId = uri.lastPathSegment
        var artworkUri: Uri? = null
        var localFile: File? = null
        var signature: String? = null

        // El proveedor está exportado (lo leen Android Auto y la interfaz del sistema), así que el
        // identificador no es de fiar: getLastPathSegment decodifica %2F, y sin estas comprobaciones
        // otra aplicación podía leer cualquier fichero privado ("rl_..%2Fshared_prefs%2F...") o
        // hacer que esta descargara direcciones arbitrarias ("ir_" con cualquier URL).
        if (albumId == null || !ArtworkIds.isAcceptable(albumId)) {
            throw FileNotFoundException("Identificador de carátula no válido")
        }

        if (albumId.startsWith("rl_")) {
            // Local radio cover: stored in our app-private files dir, which other processes
            // (SystemUI media controls, Android Auto) cannot open directly. Reading it here in the
            // provider's own process and piping the bytes makes it accessible cross-process.
            val file = RadioCoverArtDownloader.getLocalCoverFile(albumId.substring("rl_".length))
            if (!ArtworkIds.isInside(file, RadioCoverArtDownloader.getCoverDir())) {
                throw FileNotFoundException("Carátula fuera de su carpeta")
            }
            localFile = file
        } else if (albumId.startsWith("ir_")) {
            val decodedUrl = verifiedRadioUrl(albumId.substring("ir_".length))
            if (decodedUrl == null || !ArtworkIds.isAllowedRadioUrl(decodedUrl)) {
                throw FileNotFoundException("Carátula no válida")
            }
            artworkUri = Uri.parse(decodedUrl)
        } else {
            artworkUri = Uri.parse(CustomGlideRequest.createUrl(albumId, Preferences.getImageSize()))
            // La misma firma que les pone la interfaz (CustomGlideRequest.createRequestOptions):
            // así las dos comparten la entrada de la caché en vez de guardar cada carátula dos veces.
            signature = albumId
        }

        try {
            // use pipe to communicate between background thread and caller of openFile()
            val pipe = ParcelFileDescriptor.createPipe()
            val readSide = pipe[0]
            val writeSide = pipe[1]

            // perform loading in background thread to avoid blocking UI
            executor!!.execute {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeSide).use { out ->
                        // local radio cover: read directly from disk; otherwise fetch via Glide
                        val file: File = localFile ?: run {
                            var fileRequest = Glide.with(context!!)
                                .asFile()
                                .load(artworkUri)
                                .diskCacheStrategy(DiskCacheStrategy.DATA)
                            if (signature != null) fileRequest = fileRequest.signature(ObjectKey(signature))
                            if (Preferences.isDataSavingMode()) fileRequest = fileRequest.onlyRetrieveFromCache(true)
                            // Con límite: sin él, una descarga atascada dejaba ocupado para siempre
                            // uno de los pocos hilos del proveedor.
                            val future = fileRequest.submit()
                            try {
                                future.get(LOAD_TIMEOUT_S, TimeUnit.SECONDS)
                            } catch (e: TimeoutException) {
                                future.cancel(true)
                                throw e
                            }
                        }

                        // copy artwork down pipe returned by ContentProvider
                        try {
                            FileInputStream(file).use { input -> input.copyTo(out, 8192) }
                        } catch (e: Exception) {
                            writeSide.closeWithError("Failed to load image: ${e.message}")
                        }
                    }
                } catch (e: Exception) {
                    try {
                        writeSide.closeWithError("Failed to load image: ${e.message}")
                    } catch (ignored: IOException) {
                    }
                }
            }

            return readSide
        } catch (e: IOException) {
            throw FileNotFoundException("Could not create pipe: ${e.message}")
        }
    }

    override fun onCreate(): Boolean {
        executor = Executors.newFixedThreadPool(maxOf(2, Runtime.getRuntime().availableProcessors() / 2))
        return true
    }

    override fun shutdown() {
        val executor = executor ?: return
        executor.shutdown()
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) executor.shutdownNow()
        } catch (e: InterruptedException) {
            executor.shutdownNow()
        }
    }

    override fun query(uri: Uri, strings: Array<out String>?, s: String?, strings1: Array<out String>?, s1: String?): Cursor? = null

    override fun getType(uri: Uri): String = ""

    override fun insert(uri: Uri, contentValues: ContentValues?): Uri? = null

    override fun delete(uri: Uri, s: String?, strings: Array<out String>?): Int = 0

    override fun update(uri: Uri, contentValues: ContentValues?, s: String?, strings: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = BuildConfig.APPLICATION_ID + ".albumart.provider"
        const val ALBUM_ART = "albumArt"
        private const val LOAD_TIMEOUT_S = 30L

        private val uriMatcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(AUTHORITY, "albumArt/*", 1)
        }

        /** Tamaño de la firma de los identificadores "ir_" (bytes de HMAC-SHA256 que se conservan). */
        private const val SIGNATURE_BYTES = 16
        private const val SIGNATURE_KEY_PREF = "artwork_link_key"
        private const val BASE64_FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

        /**
         * Identificador "ir_" para la carátula de una emisora que está en una URL externa. Va
         * firmado con una clave de esta instalación: el proveedor está exportado y, sin firma,
         * cualquier app podía pedirle que descargara la dirección que quisiera (también de la red
         * local, sin el permiso que exige Android 17) y leer la respuesta.
         */
        @JvmStatic
        fun radioArtworkId(url: String): String {
            val encodedUrl = Base64.encodeToString(url.toByteArray(Charsets.UTF_8), BASE64_FLAGS)
            return "ir_" + encodedUrl + "." + sign(encodedUrl)
        }

        private fun sign(value: String): String = try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(signatureKey(), "HmacSHA256"))
            val full = mac.doFinal(value.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(full.copyOf(SIGNATURE_BYTES), BASE64_FLAGS)
        } catch (e: GeneralSecurityException) {
            throw IllegalStateException(e)
        }

        @Synchronized
        private fun signatureKey(): ByteArray {
            val prefs = App.getInstance().preferences
            val stored = prefs.getString(SIGNATURE_KEY_PREF, null)
            if (stored != null) return Base64.decode(stored, Base64.NO_WRAP)
            val key = ByteArray(32)
            SecureRandom().nextBytes(key)
            prefs.edit().putString(SIGNATURE_KEY_PREF, Base64.encodeToString(key, Base64.NO_WRAP)).apply()
            return key
        }

        /** La URL de un identificador "ir_" con firma válida, o null. */
        private fun verifiedRadioUrl(signedId: String): String? {
            val (encodedUrl, signature) = ArtworkIds.split(signedId) ?: return null
            if (!ArtworkIds.hasValidSignature(encodedUrl, signature, ::sign)) return null
            return try {
                String(Base64.decode(encodedUrl, Base64.URL_SAFE), Charsets.UTF_8)
            } catch (e: IllegalArgumentException) {
                null
            }
        }

        @JvmStatic
        fun contentUri(artworkId: String): Uri = Uri.Builder()
            .scheme(ContentResolver.SCHEME_CONTENT)
            .authority(AUTHORITY)
            .appendPath(ALBUM_ART)
            .appendPath(artworkId)
            .build()
    }
}
