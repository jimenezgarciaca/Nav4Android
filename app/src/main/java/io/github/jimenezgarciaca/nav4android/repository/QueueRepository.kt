package io.github.jimenezgarciaca.nav4android.repository

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.media3.common.MediaItem
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.Queue
import io.github.jimenezgarciaca.nav4android.service.QueueSections
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.PlayQueue
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class QueueRepository {
    private val queueDao = AppDatabase.getInstance().queueDao()

    fun getLiveQueue(): LiveData<List<Queue>> = queueDao.getAll()

    fun getMedia(): List<Child> = getQueueRows()

    fun getPlayQueue(): MutableLiveData<PlayQueue?> {
        val playQueue = MutableLiveData<PlayQueue?>()
        Log.d(TAG, "Getting play queue from server...")

        App.getSubsonicClientInstance(false).bookmarksClient.getPlayQueue().enqueueSubsonic(onFailure = {
            Log.e(TAG, "Failed to get play queue")
            playQueue.value = null
        }) { response ->
            val serverQueue = response?.playQueue
            if (serverQueue != null) {
                Log.d(TAG, "Server returned play queue with ${serverQueue.entries?.size ?: 0} items")
            } else {
                Log.d(TAG, "Server returned no play queue")
            }
            playQueue.value = serverQueue
        }

        return playQueue
    }

    fun savePlayQueue(ids: List<String>, current: String?, position: Long) {
        Log.d(TAG, "Saving play queue to server - Items: ${ids.size}")
        App.getSubsonicClientInstance(false).bookmarksClient.savePlayQueue(ids, current, position)
            .enqueueSubsonic(onFailure = { Log.e(TAG, "Play queue save failed") }) { response ->
                Log.d(TAG, if (response != null) "Play queue saved successfully" else "Play queue save failed")
            }
    }

    /**
     * Sustituye la copia de la cola por la lista del reproductor (ver QueueMirror). Conserva por
     * id la marca de última reproducción y la posición guardada de cada canción.
     */
    fun replaceFromPlayer(items: List<MediaItem>) {
        val snapshot = ArrayList(items)
        DB_EXECUTOR.execute {
            val previous = HashMap<String, Queue>()
            for (row in queueDao.getAllSimple()) previous.putIfAbsent(row.id, row)

            val rows = ArrayList<Queue>(snapshot.size)
            for (item in snapshot) {
                val child = MappingUtil.mapToChild(item) ?: continue
                val row = Queue(child)
                row.trackOrder = rows.size
                row.section = QueueSections.sectionOf(item)
                row.ctxPos = QueueSections.ctxPosOf(item)
                val old = previous[child.id]
                if (old != null) {
                    row.lastPlay = old.lastPlay
                    row.playingChanged = old.playingChanged
                    row.streamId = old.streamId
                }
                rows.add(row)
            }
            queueDao.replaceQueue(rows)
        }
    }

    /** Filas de la cola en orden, con su parte y posición en el origen. Bloquea: no llamar desde el hilo principal. */
    fun getQueueRows(): List<Queue> = readBlocking(emptyList()) { queueDao.getAllSimple() }

    fun deleteAll() {
        DB_EXECUTOR.execute { queueDao.deleteAll() }
    }

    fun count(): Int = readBlocking(0) { queueDao.count() }

    fun setLastPlayedTimestamp(id: String?) {
        DB_EXECUTOR.execute { queueDao.setLastPlay(id, System.currentTimeMillis()) }
    }

    /**
     * Marks a song as the one to come back to, and stores how far into it playback had got.
     * This write moves both columns together, so a pause cannot leave the pointer on one row
     * and the position on another. setLastPlayedTimestamp moves last_play on its own, so a
     * song reached by a track change can still carry a position from an earlier pause.
     */
    fun setResumePoint(id: String?, positionMs: Long) {
        // Update the queue row for the launch-restore path which reads it back from the DB.
        // (MediaManager.setResumePoint also writes the local store for long tracks.)
        DB_EXECUTOR.execute { queueDao.setResumePoint(id, System.currentTimeMillis(), positionMs) }
    }

    fun getLastPlayedMedia(): Queue? = readBlocking(null) { queueDao.getLastPlayed() }

    private companion object {
        const val TAG = "QueueRepository"
        val DB_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor()
    }
}
