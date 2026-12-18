package io.github.jimenezgarciaca.nav4android.service

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.exoplayer.scheduler.Scheduler
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@UnstableApi
class DownloaderService : DownloadService(
    FOREGROUND_NOTIFICATION_ID,
    DownloadService.DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID,
    R.string.exo_download_notification_channel_name,
    0,
) {
    override fun getDownloadManager(): DownloadManager {
        // Media3 lo pide una sola vez por proceso: es el arranque de las descargas.
        DownloadProgressState.clearStaleNotification(this)
        val downloadManager = DownloadUtil.getDownloadManager(this)
        downloadManager.addListener(TerminalStateNotificationHelper(this))
        return downloadManager
    }

    // Sin planificador: el manifiesto nunca declaró PlatformScheduler.PlatformSchedulerService, así
    // que programar el trabajo fallaba. Las descargas que esperan red (o Wi-Fi) se reanudan con la
    // aplicación abierta; a cambio no hace falta el permiso RECEIVE_BOOT_COMPLETED.
    override fun getScheduler(): Scheduler? = null

    /**
     * Aviso de primer plano: "Descargando <canción>" con "X de N • velocidad". Los contadores de la
     * tanda no bajan cuando Media3 quita de su lista las descargas terminadas.
     */
    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        @Requirements.RequirementFlags notMetRequirements: Int,
    ): Notification {
        val total = maxOf(batchMaxTotal, downloads.size)
        val completed = batchCompletedCount

        // La canción en curso, o la siguiente en cola con título conocido.
        val currentTrack = downloads.firstOrNull { it.state == Download.STATE_DOWNLOADING }
            ?.let { trackTitlesCache[it.request.id] }
            ?: downloads.asSequence()
                .filter { it.state != Download.STATE_COMPLETED }
                .mapNotNull { trackTitlesCache[it.request.id] }
                .firstOrNull()

        val contentTitle = if (currentTrack != null) {
            getString(R.string.notification_downloading_title, currentTrack)
        } else {
            getString(R.string.notification_downloading)
        }

        val contentText = if (total > 0) {
            val currentIndex = minOf(completed + 1, total)
            getString(R.string.notification_download_progress_format, currentIndex, total) +
                if (currentSpeedBytesPerSec > 0f) " • " + formatSpeed(currentSpeedBytesPerSec) else " • ? KB/s"
        } else {
            getString(R.string.notification_downloading_progress)
        }

        return NotificationCompat.Builder(this, DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_download)
            .setProgress(total, completed, false)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .build()
    }

    /** Reúne las descargas terminadas y fallidas de una tanda en un solo aviso final. */
    private class TerminalStateNotificationHelper(context: Context) : DownloadManager.Listener {
        private val context: Context = context.applicationContext

        // Se reinician al empezar cada tanda (cuando la cola pasa de vacía a no vacía).
        private val completedCount = AtomicInteger(0)
        private val failedCount = AtomicInteger(0)

        private var lastBytesTotal = 0L
        private var lastSampleMs = 0L
        private var speedBytesPerSec = 0f

        override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
            when (download.state) {
                Download.STATE_DOWNLOADING, Download.STATE_QUEUED -> {
                    updateMaxTotal(downloadManager)
                    updateSpeed(downloadManager)
                    primeTrackTitle(download)
                    return
                }
                Download.STATE_COMPLETED -> {
                    batchCompletedCount = completedCount.incrementAndGet()
                    DownloaderManager.updateRequestDownload(download)
                }
                Download.STATE_FAILED -> {
                    DownloaderManager.failRequestDownload(download)
                    failedCount.incrementAndGet()
                    batchCompletedCount = completedCount.get() + failedCount.get()
                }
                // RESTARTING y STOPPED no son finales; REMOVING va por onDownloadRemoved.
                else -> return
            }

            // Tras un estado final, se mira si la cola entera ha terminado.
            val queueEmpty = downloadManager.currentDownloads.none {
                it.state == Download.STATE_QUEUED ||
                    it.state == Download.STATE_DOWNLOADING ||
                    it.state == Download.STATE_RESTARTING
            }
            if (queueEmpty) {
                postFinalNotification()
                completedCount.set(0)
                failedCount.set(0)
                speedBytesPerSec = 0f
                currentSpeedBytesPerSec = 0f
                batchMaxTotal = 0
                batchCompletedCount = 0
                trackTitlesCache.clear()
                lastBytesTotal = 0
                lastSampleMs = 0
            }
        }

        override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
            DownloaderManager.removeRequestDownload(download)
        }

        private fun updateSpeed(downloadManager: DownloadManager) {
            val nowMs = SystemClock.elapsedRealtime()
            val totalBytes = downloadManager.currentDownloads.sumOf { it.bytesDownloaded }
            if (lastSampleMs > 0) {
                val elapsed = nowMs - lastSampleMs
                if (elapsed > 500) {
                    speedBytesPerSec = (totalBytes - lastBytesTotal) * 1000f / elapsed
                    lastBytesTotal = totalBytes
                    lastSampleMs = nowMs
                }
            } else {
                lastBytesTotal = totalBytes
                lastSampleMs = nowMs
            }
            currentSpeedBytesPerSec = speedBytesPerSec
        }

        /** Mantiene el total de la tanda aunque Media3 quite de su lista lo terminado. */
        private fun updateMaxTotal(downloadManager: DownloadManager) {
            val currentSize = downloadManager.currentDownloads.size
            if (currentSize > batchMaxTotal) {
                batchMaxTotal = currentSize
            } else if (batchMaxTotal > 0 && batchCompletedCount >= batchMaxTotal && currentSize == 1) {
                // Tanda nueva: la anterior terminó pero no se llegó a reiniciar.
                batchMaxTotal = 0
                batchCompletedCount = 0
                completedCount.set(0)
                failedCount.set(0)
                trackTitlesCache.clear()
            }
        }

        /**
         * Título de la canción para el aviso de progreso. Media3 avisa en el hilo principal, así que
         * la consulta a la tabla va en TITLE_LOOKUP; el siguiente refresco del aviso lo recoge.
         */
        private fun primeTrackTitle(download: Download) {
            val id = download.request.id
            if (trackTitlesCache.containsKey(id)) return
            TITLE_LOOKUP.execute {
                val title = DownloaderManager.getDownloadNotificationMessage(id)
                if (title != null) trackTitlesCache.putIfAbsent(id, title)
            }
        }

        private fun postFinalNotification() {
            val done = completedCount.get()
            val failed = failedCount.get()
            val resources = context.resources

            val notification = when {
                done > 0 && failed == 0 -> buildSummaryNotification(
                    context.getString(R.string.notification_downloads_complete),
                    resources.getQuantityString(R.plurals.notification_tracks_downloaded, done, done),
                    R.drawable.ic_check_circle,
                )
                done > 0 -> buildSummaryNotification(
                    context.getString(R.string.notification_downloads_complete),
                    context.getString(R.string.notification_download_mixed_result, done, failed),
                    R.drawable.ic_check_circle,
                )
                else -> buildSummaryNotification(
                    context.getString(R.string.notification_download_failed),
                    resources.getQuantityString(R.plurals.notification_tracks_failed, failed, failed),
                    R.drawable.ic_error,
                )
            }

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(TERMINAL_NOTIFICATION_ID, notification)
        }

        private fun buildSummaryNotification(title: String, text: String, iconRes: Int): Notification =
            NotificationCompat.Builder(context, DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(iconRes)
                .setOngoing(false)
                .setAutoCancel(false)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setOnlyAlertOnce(true)
                .build()
    }

    private companion object {
        // Aviso de primer plano: lo gestiona Media3 y debe ser el 1.
        const val FOREGROUND_NOTIFICATION_ID = 1

        // Aviso final de la tanda: id fijo para que cada uno sustituya al anterior.
        const val TERMINAL_NOTIFICATION_ID = 2

        // Los escribe TerminalStateNotificationHelper y los lee getForegroundNotification.
        @Volatile var currentSpeedBytesPerSec = 0f
        @Volatile var batchMaxTotal = 0
        @Volatile var batchCompletedCount = 0

        // mediaId → título de la canción.
        val trackTitlesCache = ConcurrentHashMap<String, String>()

        // Los avisos de Media3 llegan en el hilo principal: la consulta del título va aparte.
        val TITLE_LOOKUP: ExecutorService = Executors.newSingleThreadExecutor()

        fun formatSpeed(bytesPerSec: Float): String = when {
            bytesPerSec >= 1_000_000f -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / 1_000_000f)
            bytesPerSec >= 1_000f -> String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1_000f)
            else -> String.format(Locale.US, "%.0f B/s", bytesPerSec)
        }
    }
}
