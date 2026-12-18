package io.github.jimenezgarciaca.nav4android.repository

import androidx.lifecycle.LiveData
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.Download
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class DownloadRepository {
    private val downloadDao = AppDatabase.getInstance().downloadDao()

    fun getLiveDownload(): LiveData<List<Download>> = downloadDao.getAll()

    // Lecturas en otro hilo y esperando el resultado: los llamantes las usan desde el principal.
    private fun <T> readOffMain(default: T, read: () -> T): T {
        var result = default
        val thread = Thread { result = read() }
        thread.start()
        try {
            thread.join()
        } catch (e: InterruptedException) {
            e.printStackTrace()
        }
        return result
    }

    fun getAllDownloads(): List<Download> = readOffMain(emptyList()) { downloadDao.getAllSync() }

    fun getDownload(id: String?): Download? = readOffMain(null) { downloadDao.getOne(id) }

    fun getFailedDownloads(): List<Download> = readOffMain(emptyList()) { downloadDao.getFailedSync() }

    fun insert(download: Download) {
        DOWNLOAD_WRITE_EXECUTOR.execute { downloadDao.insert(download) }
    }

    fun update(id: String?) {
        DOWNLOAD_WRITE_EXECUTOR.execute { downloadDao.update(id) }
    }

    /** Como insert, pero sin pisar una fila ya completa. */
    fun insertKeepingCompleted(download: Download) {
        DOWNLOAD_WRITE_EXECUTOR.execute { downloadDao.insertKeepingCompleted(download) }
    }

    /** Solo si no hay fila con ese id. */
    fun insertIfAbsent(download: Download) {
        DOWNLOAD_WRITE_EXECUTOR.execute { downloadDao.insertAllKeepingExisting(listOf(download)) }
    }

    fun setPlaylistIfMissing(id: String?, playlistId: String?, playlistName: String?) {
        DOWNLOAD_WRITE_EXECUTOR.execute { downloadDao.setPlaylistIfMissing(id, playlistId, playlistName) }
    }

    /** Borra las filas del gestor de descargas y deja las de la carpeta propia. */
    fun deleteInternal() {
        DOWNLOAD_WRITE_EXECUTOR.execute { downloadDao.deleteInternal() }
    }

    /** Como delete, pero respeta la fila si es de la carpeta propia. */
    fun deleteInternalById(id: String?) {
        DOWNLOAD_WRITE_EXECUTOR.execute { downloadDao.deleteInternalById(id) }
    }

    fun deleteAll() {
        DOWNLOAD_WRITE_EXECUTOR.execute { downloadDao.deleteAll() }
    }

    fun delete(id: String?) {
        DOWNLOAD_WRITE_EXECUTOR.execute { downloadDao.delete(id) }
    }

    fun deleteFailed(id: String?) {
        DOWNLOAD_WRITE_EXECUTOR.execute { downloadDao.deleteFailed(id) }
    }

    fun delete(ids: List<String>) {
        DOWNLOAD_WRITE_EXECUTOR.execute { downloadDao.deleteByIds(ids) }
    }

    private companion object {
        val DOWNLOAD_WRITE_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor()
    }
}
