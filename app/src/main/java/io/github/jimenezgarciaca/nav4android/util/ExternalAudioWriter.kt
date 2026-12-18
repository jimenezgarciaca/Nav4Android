package io.github.jimenezgarciaca.nav4android.util

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository
import io.github.jimenezgarciaca.nav4android.service.DownloadProgressState
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.function.Consumer

@UnstableApi
object ExternalAudioWriter {

    private val EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor()
    private val PENDING: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private const val BUFFER_SIZE = 8192
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 60_000

    // One-off error notification IDs — distinct from Path A (1, 2) and Path B (1012, 1013)
    private const val NO_FOLDER_NOTIFICATION_ID = 1010
    private const val FOLDER_ERROR_NOTIFICATION_ID = 1009

    private val EXTENSION = Regex("""\.[^.]+$""")

    @JvmStatic
    fun isPending(mediaId: String?): Boolean = mediaId != null && PENDING.contains(mediaId)

    private fun findFile(dir: DocumentFile, fileName: String): DocumentFile? {
        val normalized = ExternalAudioReader.normalizeForComparison(fileName)
        for (file in dir.listFiles()) {
            if (file.isDirectory) continue
            val existing = file.name
            if (existing != null && ExternalAudioReader.normalizeForComparison(existing) == normalized) {
                return file
            }
        }
        return null
    }

    /** El fichero de esta carpeta al que apunta la fila de la canción, si sigue existiendo. */
    private fun findOwnFile(context: Context, songId: String, treeUri: String): DocumentFile? {
        val row = AppDatabase.getInstance().downloadDao().getOne(songId)
        val uri = row?.downloadUri
        if (uri == null || !uri.startsWith("content:")) return null
        val fileUri = Uri.parse(uri)
        if (!ExternalAudioReader.inFolder(fileUri, treeUri)) return null
        val file = DocumentFile.fromSingleUri(context, fileUri)
        return if (file != null && file.exists()) file else null
    }

    private fun metadataKeyOf(file: DocumentFile): String? =
        file.name?.let { ExternalAudioReader.normalizeForComparison(it.replaceFirst(EXTENSION, "")) }

    /** El fichero ya escrito vale si su tamaño coincide con el del servidor o, sin él, con el apuntado. */
    private fun matches(file: DocumentFile, metadataKey: String?, remoteLength: Long): Boolean {
        val localLength = file.length()
        if (remoteLength > 0) return localLength == remoteLength
        val recordedSize = ExternalDownloadMetadataStore.getSize(metadataKey)
        return recordedSize != null && localLength == recordedSize
    }

    private fun keepExisting(
        context: Context,
        file: DocumentFile,
        metadataKey: String?,
        child: Child,
        playlistId: String?,
        playlistName: String?,
    ) {
        ExternalDownloadMetadataStore.recordSize(metadataKey, file.length())
        recordDownload(child, file.uri, playlistId, playlistName)
        ExternalAudioReader.refreshCacheAsync()
        // Already exists — count as a quiet skip so progress resolves correctly
        DownloadProgressState.getInstance().onSkipped(context)
    }

    @JvmStatic
    fun downloadToUserDirectory(context: Context?, child: Child?) {
        downloadToUserDirectory(context, child, null, null)
    }

    @JvmStatic
    fun downloadToUserDirectory(context: Context?, child: Child?, playlistId: String?, playlistName: String?) {
        if (context == null || child == null) return
        val appContext = context.applicationContext
        val mediaItem = MappingUtil.mapDownload(child)
        val fallbackName = child.title ?: child.id

        // Register with the progress tracker BEFORE submitting to the executor so the
        // total count is accurate even when many tracks are enqueued in rapid succession.
        DownloadProgressState.getInstance().onEnqueue(appContext)

        PENDING.add(child.id)
        EXECUTOR.execute {
            try {
                performDownload(appContext, mediaItem?.requestMetadata?.mediaUri, fallbackName, child, playlistId, playlistName)
            } finally {
                PENDING.remove(child.id)
            }
        }
    }

    private fun performDownload(
        context: Context,
        mediaUri: Uri?,
        fallbackName: String,
        child: Child,
        playlistId: String?,
        playlistName: String?,
    ) {
        val progress = DownloadProgressState.getInstance()
        progress.setCurrentTrackTitle(child.title ?: fallbackName)

        val uriString = Preferences.getDownloadDirectoryUri()
        if (uriString == null) {
            notifyUnavailable(context)
            progress.onFailed(context)
            return
        }

        val directory = DocumentFile.fromTreeUri(context, Uri.parse(uriString))
        if (directory == null || !directory.canWrite()) {
            progress.onFailed(context)
            notifyFolderError(context)
            return
        }

        // Mismo nombre que lee ExternalAudioReader.
        var baseName = ExternalAudioReader.baseName(child)
        if (ExternalAudioReader.sanitizeFileName(baseName).isEmpty()) baseName = "download"
        var metadataKey: String? = null

        if (mediaUri == null) {
            progress.onFailed(context)
            return
        }

        val scheme = mediaUri.scheme?.lowercase(Locale.ROOT) ?: ""

        var connection: HttpURLConnection? = null
        var sourceDocument: DocumentFile? = null
        var sourceFile: File? = null
        var remoteLength = -1L
        var mimeType: String? = null
        var targetFile: DocumentFile? = null

        try {
            when (scheme) {
                "http", "https" -> {
                    // Adds the server's custom headers, following redirects itself so they never
                    // reach another host.
                    val opened = ServerHeaders.openConnectionForActiveServer(mediaUri.toString(), Consumer { c ->
                        c.connectTimeout = CONNECT_TIMEOUT_MS
                        c.readTimeout = READ_TIMEOUT_MS
                        c.setRequestProperty("Accept-Encoding", "identity")
                    })
                    connection = opened
                    opened.connect()

                    if (opened.responseCode >= HttpURLConnection.HTTP_BAD_REQUEST) {
                        progress.onFailed(context)
                        return
                    }

                    mimeType = opened.contentType
                    remoteLength = opened.contentLengthLong
                }
                "content" -> {
                    sourceDocument = DocumentFile.fromSingleUri(context, mediaUri)
                    mimeType = context.contentResolver.getType(mediaUri)
                    if (sourceDocument != null) remoteLength = sourceDocument.length()
                }
                "file" -> {
                    val path = mediaUri.path
                    if (path != null) {
                        val file = File(path)
                        sourceFile = file
                        if (file.exists()) remoteLength = file.length()
                    }
                    val ext = MimeTypeMap.getFileExtensionFromUrl(mediaUri.toString())
                    if (!ext.isNullOrEmpty()) {
                        mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                    }
                }
                else -> {
                    progress.onFailed(context)
                    return
                }
            }

            val type = if (mimeType.isNullOrEmpty()) "application/octet-stream" else mimeType

            var extension: String? = MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
            if (extension.isNullOrEmpty()) extension = extensionOf(sourceDocument?.name)
            if (extension.isNullOrEmpty()) extension = extensionOf(sourceFile?.name)
            if (extension.isNullOrEmpty()) {
                val suffix = child.suffix
                extension = if (!suffix.isNullOrEmpty()) suffix else "bin"
            }

            // Primero el fichero de la fila de esta canción: puede llevar otro nombre o extensión.
            val ownFile = findOwnFile(context, child.id, uriString)
            // Si otra fila apunta al mismo fichero (choque de versiones anteriores), no se sabe de
            // quién es: ni se da por bueno ni se borra, y esta canción va con su id.
            if (ownFile != null && !ExternalAudioReader.ownedByAnother(ownFile.uri, child.id)) {
                val ownKey = metadataKeyOf(ownFile)
                if (matches(ownFile, ownKey, remoteLength)) {
                    keepExisting(context, ownFile, ownKey, child, playlistId, playlistName)
                    return
                }
                ownFile.delete()
                ExternalDownloadMetadataStore.remove(ownKey)
            }

            var fileBase = baseName
            var existingFile = findFile(directory, ExternalAudioReader.sanitizeFileName(fileBase) + "." + extension)
            // Otra canción con el mismo "artista - título (álbum)" ya tiene ese fichero: borrarlo la
            // dejaba sin descarga. Esta lleva su id en el nombre; los ficheros sin choque no cambian.
            if (existingFile != null && ExternalAudioReader.ownedByAnother(existingFile.uri, child.id)) {
                fileBase = ExternalAudioReader.withId(baseName, child.id)
                existingFile = findFile(directory, ExternalAudioReader.sanitizeFileName(fileBase) + "." + extension)
            }
            metadataKey = ExternalAudioReader.normalizeForComparison(fileBase)
            val fileName = ExternalAudioReader.sanitizeFileName(fileBase) + "." + extension

            if (existingFile != null && existingFile.exists()) {
                if (matches(existingFile, metadataKey, remoteLength)) {
                    keepExisting(context, existingFile, metadataKey, child, playlistId, playlistName)
                    return
                }
                existingFile.delete()
                ExternalDownloadMetadataStore.remove(metadataKey)
            }

            val created = directory.createFile(type, fileName)
            if (created == null) {
                progress.onFailed(context)
                return
            }
            targetFile = created

            val targetUri = created.uri
            openInputStream(context, mediaUri, scheme, connection, sourceFile).use { input ->
                val out = context.contentResolver.openOutputStream(targetUri)
                if (out == null) {
                    created.delete()
                    ExternalDownloadMetadataStore.remove(metadataKey)
                    progress.onFailed(context)
                    return
                }
                out.use {
                    val buffer = ByteArray(BUFFER_SIZE)
                    var total = 0L
                    var lastProgressMs = 0L
                    while (true) {
                        val len = input.read(buffer)
                        if (len == -1) break
                        out.write(buffer, 0, len)
                        total += len
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastProgressMs > 500) {
                            progress.reportBytesProgress(context, total)
                            lastProgressMs = now
                        }
                    }
                    out.flush()

                    if (total <= 0 || (remoteLength > 0 && total != remoteLength)) {
                        created.delete()
                        ExternalDownloadMetadataStore.remove(metadataKey)
                        progress.onFailed(context)
                        return
                    }

                    ExternalDownloadMetadataStore.recordSize(metadataKey, total)
                    recordDownload(child, targetUri, playlistId, playlistName)
                    progress.onSuccess(context)
                    ExternalAudioReader.refreshCacheAsync()
                }
            }
        } catch (e: Exception) {
            // Solo se olvida el tamaño del fichero que se estaba escribiendo: el de otro sigue valiendo.
            if (targetFile != null) {
                targetFile.delete()
                ExternalDownloadMetadataStore.remove(metadataKey)
            }
            progress.onFailed(context)
        } finally {
            connection?.disconnect()
        }
    }

    private fun extensionOf(name: String?): String? {
        if (name == null) return null
        val dot = name.lastIndexOf('.')
        return if (dot >= 0 && dot < name.length - 1) name.substring(dot + 1) else null
    }

    /**
     * Shown only when the user hasn't set a download folder at all — this is a one-off actionable
     * notification that remains separate from the progress flow because the user needs to take
     * action in Settings before anything else can proceed.
     */
    private fun notifyUnavailable(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val settingsIntent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
        val openSettings = PendingIntent.getActivity(
            context, 0, settingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID)
            .setContentTitle("No download folder set")
            .setContentText("Tap to set one in settings")
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setContentIntent(openSettings)
            .setAutoCancel(true)

        manager.notify(NO_FOLDER_NOTIFICATION_ID, builder.build())
    }

    /**
     * Shown only when the download folder exists but is not writable — separate from the progress
     * flow since it indicates a setup problem the user must resolve.
     */
    private fun notifyFolderError(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val builder = NotificationCompat.Builder(context, DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Download folder error")
            .setContentText("Cannot write to the selected folder")
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setAutoCancel(true)
        manager.notify(FOLDER_ERROR_NOTIFICATION_ID, builder.build())
    }

    private fun recordDownload(child: Child, fileUri: Uri?, playlistId: String?, playlistName: String?) {
        val download = Download(child)
        MusicUtil.applyTranscodedDownloadMetadata(download)
        download.downloadState = 1
        download.playlistId = playlistId
        download.playlistName = playlistName

        if (fileUri != null) download.downloadUri = fileUri.toString()

        // Volver a descargarla desde un álbum no le quita la lista con la que se bajó.
        if (playlistId == null) {
            val existing = AppDatabase.getInstance().downloadDao().getOne(child.id)
            if (existing != null) {
                download.playlistId = existing.playlistId
                download.playlistName = existing.playlistName
            }
        }

        DownloadRepository().insert(download)
    }

    @Throws(IOException::class)
    private fun openInputStream(
        context: Context,
        mediaUri: Uri,
        scheme: String,
        connection: HttpURLConnection?,
        sourceFile: File?,
    ): InputStream = when (scheme) {
        "http", "https" -> connection?.inputStream ?: throw IOException("Connection not initialized")
        "content" -> context.contentResolver.openInputStream(mediaUri) ?: throw IOException("Cannot open content stream")
        "file" -> {
            if (sourceFile == null || !sourceFile.exists()) throw IOException("Missing source file")
            FileInputStream(sourceFile)
        }
        else -> throw IOException("Unsupported scheme $scheme")
    }
}
