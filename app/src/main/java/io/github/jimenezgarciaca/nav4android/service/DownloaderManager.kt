package io.github.jimenezgarciaca.nav4android.service

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadIndex
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository
import io.github.jimenezgarciaca.nav4android.subsonic.utils.StringUtil
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import io.github.jimenezgarciaca.nav4android.model.Download as DownloadRow

/**
 * @param loadIndex false cuando el índice se está vaciando (cambio de almacenamiento al arrancar):
 *                  sus entradas ya no valen y harían pasar por descargadas canciones que no lo están.
 */
@UnstableApi
class DownloaderManager(context: Context, downloadManager: DownloadManager, loadIndex: Boolean) {
    private val context: Context = context.applicationContext
    private val downloadIndex: DownloadIndex = downloadManager.downloadIndex

    init {
        downloads.clear()
        if (loadIndex) loadDownloads()
    }

    /** Descarga completa. Las que están en cola o borrándose no cuentan. */
    fun isDownloaded(mediaId: String): Boolean = downloads[mediaId]?.state == Download.STATE_COMPLETED

    fun isDownloaded(mediaItem: MediaItem): Boolean = isDownloaded(mediaItem.mediaId)

    /** Alguna descargada o pendiente, para ofrecer quitarlas (también se cancela lo pendiente). */
    fun areDownloaded(mediaItems: List<MediaItem>): Boolean =
        mediaItems.any { isDownloaded(it.mediaId) || isRequested(it.mediaId) }

    /** Pedida y aún sin terminar, en esta sesión o en cola desde una anterior. */
    fun isRequested(mediaId: String): Boolean {
        if (mediaId in requested) return true
        return when (downloads[mediaId]?.state) {
            Download.STATE_QUEUED, Download.STATE_DOWNLOADING, Download.STATE_RESTARTING, Download.STATE_STOPPED -> true
            else -> false
        }
    }

    /**
     * Pide la descarga al servicio. Devuelve false solo si el servicio no aceptó el arranque; una
     * canción ya descargada o pedida no se vuelve a pedir y cuenta como hecha.
     */
    fun download(mediaItem: MediaItem, download: DownloadRow): Boolean {
        val id = mediaItem.mediaId

        // Volver a pedirla reescribía la fila en estado 0 (fuera de Descargas y, sin red, sin poder
        // sonar), perdía su lista y, con otra calidad, la bajaba otra vez dejando huérfano lo viejo.
        if (isDownloaded(id)) {
            keepRow(id, download)
            return true
        }
        if (isRequested(id)) return true
        if (DownloadUtil.isStorageChangePending(context)) {
            notifyRestartNeeded()
            return false
        }

        val uri = mediaItem.localConfiguration?.uri ?: mediaItem.requestMetadata.mediaUri
        if (uri == null) {
            Log.w(TAG, "Sin dirección de descarga")
            return false
        }

        MusicUtil.applyTranscodedDownloadMetadata(download)
        // Sin credenciales en los dos sitios: el índice de Media3 y la fila guardarían el token en
        // claro. Tienen que coincidir: la dirección de la fila es la clave con la que se busca la
        // canción en la caché de descargas al reproducirla. DownloadUtil.withServerAuth las añade al
        // hacer la petición.
        val clean = StringUtil.withoutCredentials(uri.toString()) ?: return false
        val requestUri = Uri.parse(clean)
        download.downloadUri = requestUri.toString()
        val request = buildDownloadRequest(mediaItem, requestUri)
        // Marked before the send so a completion racing this call cannot leave the id behind.
        if (!requested.add(id)) return true
        downloadRepository().insertKeepingCompleted(download)
        try {
            DownloadService.sendAddDownload(context, DownloaderService::class.java, request, false)
        } catch (e: IllegalStateException) {
            requested.remove(id)
            downloadRepository().deleteFailed(id)
            Log.w(TAG, "Download service not started", e)
            return false
        }
        return true
    }

    /** Un solo aviso por tanda: el almacenamiento de descargas cambia al reiniciar la app. */
    private fun notifyRestartNeeded() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastRestartNotice < 3000L) return
        lastRestartNotice = now
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, R.string.download_storage_dialog_sub_summary, Toast.LENGTH_LONG).show()
        }
    }

    fun download(mediaItems: List<MediaItem>, downloads: List<DownloadRow>): Int =
        mediaItems.indices.count { download(mediaItems[it], downloads[it]) }

    /**
     * Ya descargada: la fila se deja como está (con su lista, si la tiene). Si falta (tabla borrada),
     * se rehace con la uri de la descarga, que es la que la caché reconoce.
     */
    private fun keepRow(id: String, download: DownloadRow) {
        val completed = downloads[id] ?: return

        val parsed = completed.request.uri
        download.downloadState = 1
        download.downloadUri = parsed.toString()
        if (!parsed.isOpaque) {
            MusicUtil.applyTranscodeMetadata(download, parsed.getQueryParameter("format"), parsed.getQueryParameter("maxBitRate"))
        }

        val repository = downloadRepository()
        repository.insertIfAbsent(download)
        // Una fila que quedó en estado 0 (proceso muerto al terminar) vuelve a Descargas.
        repository.update(id)
        val playlistId = download.playlistId
        if (playlistId != null) repository.setPlaylistIfMissing(id, playlistId, download.playlistName)
    }

    @Suppress("UNUSED_PARAMETER")
    fun remove(mediaItem: MediaItem, download: DownloadRow?) {
        remove(mediaItem.mediaId)
    }

    fun remove(id: String) {
        try {
            DownloadService.sendRemoveDownload(context, DownloaderService::class.java, id, false)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Download service not started to remove", e)
        }
        downloadRepository().delete(id)
        downloads.remove(id)
        requested.remove(id)
    }

    fun remove(mediaItems: List<MediaItem>, downloads: List<DownloadRow?>) {
        for (i in mediaItems.indices) remove(mediaItems[i], downloads[i])
    }

    /** Puede llamarse desde cualquier hilo; el borrado de bytes va aparte. */
    fun removeAll() {
        try {
            DownloadService.sendRemoveAllDownloads(context, DownloaderService::class.java, false)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Download service not started to remove all", e)
        }
        downloadRepository().deleteAll()
        downloads.clear()
        requested.clear()
        DownloadUtil.clearDownloadCacheAsync(context)
    }

    private fun loadDownloads() {
        try {
            downloadIndex.getDownloads().use { cursor ->
                while (cursor.moveToNext()) {
                    val download = cursor.download
                    downloads[download.request.id] = download
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Failed to query downloads", e)
            return
        }

        for (orphan in downloadRepository().getFailedDownloads()) {
            val inIndex = downloads[orphan.id]
            if (inIndex == null && orphan.id !in requested) {
                downloadRepository().deleteFailed(orphan.id)
            } else if (inIndex != null && inIndex.state == Download.STATE_COMPLETED) {
                // Terminó, pero el proceso murió antes de marcar la fila: sin esto no saldría nunca en Descargas.
                downloadRepository().update(orphan.id)
            }
        }
    }

    companion object {
        private const val TAG = "DownloaderManager"

        // Lo escribe el servicio de descargas y lo leen la interfaz y otros hilos.
        private val downloads = ConcurrentHashMap<String, Download>()

        // Handed to the service and not yet finished, the map above only learns of a download once it completes.
        private val requested: MutableSet<String> = ConcurrentHashMap.newKeySet()

        @Volatile
        private var lastRestartNotice = 0L

        // Sin DownloadHelper: para un fichero progresivo solo copiaba uri y tipo, y creaba los
        // renderizadores de cada canción sin liberarlos nunca.
        private fun buildDownloadRequest(mediaItem: MediaItem, uri: Uri): DownloadRequest =
            DownloadRequest.Builder(mediaItem.mediaId, uri)
                .setMimeType(mediaItem.localConfiguration?.mimeType)
                .setData(Util.getUtf8Bytes(mediaItem.mediaId))
                .build()

        /** Lee la tabla: llamar fuera del hilo principal. */
        @JvmStatic
        fun getDownloadNotificationMessage(id: String?): String? = AppDatabase.getInstance().downloadDao().getOne(id)?.title

        @JvmStatic
        fun updateRequestDownload(download: Download) {
            val id = download.request.id
            downloadRepository().update(id)
            downloads[id] = download
            requested.remove(id)
        }

        @JvmStatic
        fun removeRequestDownload(download: Download) {
            // Lo quitó el gestor de descargas: una fila de la carpeta propia con el mismo id se queda.
            val id = download.request.id
            downloadRepository().deleteInternalById(id)
            downloads.remove(id)
            requested.remove(id)
        }

        @JvmStatic
        fun failRequestDownload(download: Download?) {
            if (download == null) return
            val id = download.request.id
            downloadRepository().deleteFailed(id)
            downloads.remove(id)
            requested.remove(id)
        }

        private fun downloadRepository() = DownloadRepository()
    }
}
