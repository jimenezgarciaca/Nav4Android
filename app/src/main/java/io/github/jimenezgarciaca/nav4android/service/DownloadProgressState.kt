package io.github.jimenezgarciaca.nav4android.service

import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.annotation.GuardedBy
import androidx.core.app.NotificationCompat
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import java.util.Locale

/**
 * Progreso de las descargas a la carpeta propia (ExternalAudioWriter) en un único aviso.
 * Todos los métodos públicos se pueden llamar desde cualquier hilo.
 */
object DownloadProgressState {
    // Path A usa (1, 2) y los errores de ExternalAudioWriter (1009, 1010).
    const val EXTERNAL_PROGRESS_NOTIFICATION_ID = 1012
    const val EXTERNAL_COMPLETE_NOTIFICATION_ID = 1013

    // Más que la espera máxima de una canción sin avance (15 s de conexión + 60 s de lectura).
    private const val PROGRESS_TIMEOUT_MS = 3 * 60 * 1000L

    private val lock = Any()

    @GuardedBy("lock") private var enqueuedCount = 0
    @GuardedBy("lock") private var completedCount = 0
    @GuardedBy("lock") private var failedCount = 0
    @GuardedBy("lock") private var skippedCount = 0

    @GuardedBy("lock") private var lastBytesTotal = 0L
    @GuardedBy("lock") private var lastSampleMs = 0L
    @GuardedBy("lock") private var currentSpeedBytesPerSec = 0f

    @Volatile
    private var currentTrackTitle: String? = null

    @JvmStatic
    fun getInstance(): DownloadProgressState = this

    /** Una vez por canción al encolarla, para que el "X de N" sea correcto. */
    fun onEnqueue(context: Context) = synchronized(lock) {
        enqueuedCount++
        postProgressNotification(context.applicationContext)
    }

    fun setCurrentTrackTitle(title: String?) {
        currentTrackTitle = title
        synchronized(lock) {
            lastBytesTotal = 0
            lastSampleMs = SystemClock.elapsedRealtime()
            currentSpeedBytesPerSec = 0f
        }
    }

    fun onSuccess(context: Context) = synchronized(lock) {
        completedCount++
        checkBatchDone(context.applicationContext)
    }

    /** La canción ya estaba: cuenta como omitida, no como error. */
    fun onSkipped(context: Context) = synchronized(lock) {
        skippedCount++
        checkBatchDone(context.applicationContext)
    }

    fun onFailed(context: Context) = synchronized(lock) {
        failedCount++
        checkBatchDone(context.applicationContext)
    }

    /** Avance en bytes de la descarga en curso: actualiza la velocidad y el aviso. */
    fun reportBytesProgress(context: Context, bytesDownloadedSoFar: Long) = synchronized(lock) {
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastSampleMs
        if (elapsed >= 500) {
            currentSpeedBytesPerSec = (bytesDownloadedSoFar - lastBytesTotal) * 1000f / elapsed
        }
        lastBytesTotal = bytesDownloadedSoFar
        lastSampleMs = now
        postProgressNotification(context.applicationContext)
    }

    /**
     * Quita un aviso de progreso que dejó un proceso anterior (muerto a mitad de las descargas a la
     * carpeta propia). No toca el de una tanda en curso en este proceso.
     */
    fun clearStaleNotification(context: Context) = synchronized(lock) {
        if (enqueuedCount > 0) return
        notificationManager(context).cancel(EXTERNAL_PROGRESS_NOTIFICATION_ID)
    }

    @GuardedBy("lock")
    private fun checkBatchDone(context: Context) {
        val doneCount = completedCount + failedCount + skippedCount
        if (doneCount >= enqueuedCount && enqueuedCount > 0) {
            postFinalNotification(context)
            reset()
        } else {
            postProgressNotification(context)
        }
    }

    @GuardedBy("lock")
    private fun postProgressNotification(context: Context) {
        val doneCount = completedCount + failedCount + skippedCount
        val total = enqueuedCount
        val title = currentTrackTitle

        val contentTitle = if (title != null) {
            context.getString(R.string.notification_downloading_title, title)
        } else {
            context.getString(R.string.notification_downloading)
        }

        val contentText = if (total > 0) {
            context.getString(R.string.notification_download_progress_format, doneCount, total) +
                if (currentSpeedBytesPerSec > 0f) " • " + formatSpeed(currentSpeedBytesPerSec) else " • ? KB/s"
        } else {
            context.getString(R.string.notification_processing)
        }

        val notification = NotificationCompat.Builder(context, DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_download)
            .setProgress(total, doneCount, false)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            // Sin servicio en primer plano el proceso puede morir a mitad: así el aviso no queda fijo.
            .setTimeoutAfter(PROGRESS_TIMEOUT_MS)
            .build()

        notificationManager(context).notify(EXTERNAL_PROGRESS_NOTIFICATION_ID, notification)
    }

    @GuardedBy("lock")
    private fun postFinalNotification(context: Context) {
        val nm = notificationManager(context)
        nm.cancel(EXTERNAL_PROGRESS_NOTIFICATION_ID)

        val resources = context.resources
        val (title, detail) = when {
            completedCount > 0 && failedCount == 0 -> context.getString(R.string.notification_downloads_complete) to
                resources.getQuantityString(R.plurals.notification_tracks_saved, completedCount, completedCount)
            completedCount > 0 -> context.getString(R.string.notification_downloads_complete) to
                context.getString(R.string.notification_download_mixed_saved, completedCount, failedCount)
            failedCount > 0 -> context.getString(R.string.notification_download_failed) to
                resources.getQuantityString(R.plurals.notification_tracks_failed, failedCount, failedCount)
            // Solo omitidas: basta con quitar el aviso de progreso.
            else -> return
        }

        val notification = NotificationCompat.Builder(context, DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(detail)
            .setSmallIcon(if (failedCount > 0 && completedCount == 0) R.drawable.ic_error else R.drawable.ic_check_circle)
            .setOngoing(false)
            .setAutoCancel(false)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
            .build()

        nm.notify(EXTERNAL_COMPLETE_NOTIFICATION_ID, notification)
    }

    @GuardedBy("lock")
    private fun reset() {
        enqueuedCount = 0
        completedCount = 0
        failedCount = 0
        skippedCount = 0
        lastBytesTotal = 0
        lastSampleMs = SystemClock.elapsedRealtime()
        currentSpeedBytesPerSec = 0f
        currentTrackTitle = null
    }

    private fun notificationManager(context: Context): NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun formatSpeed(bytesPerSec: Float): String = when {
        bytesPerSec >= 1_000_000f -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / 1_000_000f)
        bytesPerSec >= 1_000f -> String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1_000f)
        else -> String.format(Locale.US, "%.0f B/s", bytesPerSec)
    }
}
