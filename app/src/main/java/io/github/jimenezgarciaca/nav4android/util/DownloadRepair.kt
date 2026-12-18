package io.github.jimenezgarciaca.nav4android.util

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download as ExoDownload
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.database.dao.DownloadDao
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.ResponseStatus
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Rebuilds the download table from the ExoPlayer download index.
 *
 * A version bump shipped without a matching migration, so upgrading from 4.22.x dropped every table
 * in tempo_db. The audio and the ExoPlayer index that tracks it are a separate store and survived,
 * leaving files on disk and an empty Download page. The index is keyed by the same song id the
 * download table uses, so any id present there and missing here is fetched from the server again.
 *
 * Recorded as done when the server answered for every song it was asked about and at least one row
 * came back. A pass that restores nothing is tried again on a later launch, up to MAX_ATTEMPTS,
 * because the likeliest cause is being pointed at the wrong server rather than a library that truly
 * lost every track the device still holds. After that it stops, so a user it can never help does not
 * pay for the scan forever.
 *
 * Two gaps. Song ids are unique only within one server, so downloads from two servers with small
 * integer ids can put one server's title on a row that plays the other's file. And restored rows
 * carry no playlist, because nothing on the device records which playlist a download came from.
 */
@UnstableApi
object DownloadRepair {
    private const val TAG = "DownloadRepair"

    // Subsonic error code for data not found.
    private const val DATA_NOT_FOUND = 70

    private const val BATCH_SIZE = 50

    private const val ABORT_AFTER_FAILURES = 3

    private const val MAX_ATTEMPTS = 3

    private val RUNNING = AtomicBoolean(false)

    @JvmStatic
    fun repairIfNeeded(context: Context) {
        if (!RUNNING.compareAndSet(false, true)) return

        val applicationContext = context.applicationContext

        Thread({
            try {
                repair(applicationContext)
            } catch (exception: Exception) {
                Log.w(TAG, "Download repair failed", exception)
            } finally {
                RUNNING.set(false)
            }
        }, "DownloadRepair").start()
    }

    private fun repair(context: Context) {
        // Not in repairIfNeeded: reaching this opens the database, and that caller is the main thread.
        val schemaVersion = AppDatabase.getInstance().openHelper.readableDatabase.version

        if (Preferences.getRepairedDownloadDatabaseVersion() == schemaVersion) return
        if (!isUserAuthenticated()) return

        val cached = readCachedDownloads(context) ?: return

        val downloadDao = AppDatabase.getInstance().downloadDao()

        val missing = cached.filter { downloadDao.getOne(it.id) == null }

        if (missing.isEmpty()) {
            markRepaired(schemaVersion)
            return
        }

        // Resolved once, so switching servers mid pass cannot retarget the remaining songs.
        val subsonic = App.getSubsonicClientInstance(false)

        val batch = ArrayList<Download>()
        var restored = 0
        var consecutiveFailures = 0
        var retryLater = false

        try {
            for (entry in missing) {
                val song: Child? = try {
                    fetchSong(subsonic, entry.id).also { consecutiveFailures = 0 }
                } catch (exception: IOException) {
                    // One failure says nothing about the next song, so keep going. A run of them is
                    // the server rather than the songs, and the rest of the list would only buy a
                    // request timeout each.
                    retryLater = true

                    if (++consecutiveFailures < ABORT_AFTER_FAILURES) {
                        Log.w(TAG, "Skipped ${entry.id}", exception)
                        continue
                    }

                    Log.w(TAG, "Stopped the repair, $consecutiveFailures failures in a row", exception)
                    return
                }

                // Gone as far as this server is concerned.
                if (song == null) {
                    Log.d(TAG, "Skipped ${entry.id}: the server no longer has it")
                    continue
                }

                // The row is keyed by the returned id, which the index would never match again.
                if (entry.id != song.id) {
                    Log.w(TAG, "Skipped ${entry.id}: the server answered with id ${song.id}")
                    continue
                }

                val download = Download(song)
                download.downloadState = 1
                // Tal cual la del índice: es la clave de la canción en la caché de descargas.
                download.downloadUri = entry.uri
                applyTranscodeFromUri(download, entry.uri)

                batch.add(download)

                // Batched because the Downloads screen redraws on every insert.
                if (batch.size >= BATCH_SIZE) restored += flush(context, downloadDao, batch)
            }
        } finally {
            // So an abort, or a throw nothing here predicts, still commits what was fetched.
            restored += flush(context, downloadDao, batch)
            Log.d(TAG, "Restored $restored of ${missing.size} download rows")
        }

        if (retryLater) return

        if (restored > 0) {
            markRepaired(schemaVersion)
            return
        }

        // Nothing came back. Worth another launch or two in case this was the wrong server, but not
        // worth a full scan and a request per song on every launch for the rest of time.
        val attempts = Preferences.getDownloadRepairAttempts() + 1
        Preferences.setDownloadRepairAttempts(attempts)

        if (attempts >= MAX_ATTEMPTS) markRepaired(schemaVersion)
    }

    /**
     * A row can wait in the batch for many round trips, and the user can act on the Downloads screen
     * meanwhile, so the checks belong here rather than next to the fetch.
     */
    private fun flush(context: Context, downloadDao: DownloadDao, batch: MutableList<Download>): Int {
        if (batch.isEmpty()) return 0

        val writable = batch.filter {
            downloadDao.getOne(it.id) == null && DownloadUtil.getDownloadTracker(context).isDownloaded(it.id)
        }

        batch.clear()

        if (writable.isEmpty()) return 0

        // Never overwrite: a row written since the check carries a live state and a playlist.
        downloadDao.insertAllKeepingExisting(writable)

        return writable.size
    }

    // The schema version rather than a flag, so a later version repeating this finds it armed.
    private fun markRepaired(schemaVersion: Int) {
        Preferences.setDownloadDatabaseRepaired(schemaVersion)
    }

    @JvmStatic
    fun isUserAuthenticated(): Boolean =
        Preferences.getPassword() != null || (Preferences.getToken() != null && Preferences.getSalt() != null)

    // Null when the index cannot be read: a reason to retry, not an empty result to act on.
    private fun readCachedDownloads(context: Context): List<CachedDownload>? {
        val index = DownloadUtil.getDownloadManager(context).downloadIndex
        val cached = ArrayList<CachedDownload>()
        try {
            index.getDownloads(ExoDownload.STATE_COMPLETED).use { cursor ->
                while (cursor.moveToNext()) {
                    val download = cursor.download

                    // An index entry can outlive its bytes, and that row would claim a file that is gone.
                    if (download.bytesDownloaded <= 0) continue

                    val request = download.request
                    cached.add(CachedDownload(request.id, request.uri.toString()))
                }
            }
        } catch (exception: Exception) {
            Log.w(TAG, "Failed to read the download index", exception)
            return null
        }
        return cached
    }

    /**
     * Null means the server says the song is gone, which no later attempt improves on. Everything
     * else throws, because an unreadable answer looks exactly like a deleted track from here, and a
     * pass that restores anything at all is recorded as done, taking those songs down with it.
     */
    @Throws(IOException::class)
    private fun fetchSong(subsonic: Subsonic, id: String): Child? {
        val response = subsonic.browsingClient.getSong(id).execute()

        // An HTTP level refusal is about the connection or the credentials, not this song.
        if (!response.isSuccessful) {
            throw IOException("getSong for $id returned HTTP ${response.code()}")
        }

        val body = response.body() ?: throw IOException("getSong for $id returned an empty body")
        val subsonicResponse = body.subsonicResponse

        if (ResponseStatus.FAILED == subsonicResponse.status) {
            val error = subsonicResponse.error
            val code = error?.code ?: throw IOException("getSong for $id failed without an error code")

            if (code == DATA_NOT_FOUND) return null

            throw IOException("getSong for $id failed with $code ${error.message}")
        }

        return subsonicResponse.song ?: throw IOException("getSong for $id succeeded without a song")
    }

    /**
     * Same rewrite the live download path applies, but driven by the stored uri rather than the
     * current preferences, because the uri records what was actually requested at download time.
     */
    private fun applyTranscodeFromUri(download: Download, downloadUri: String) {
        val uri = Uri.parse(downloadUri)

        // getQueryParameter refuses an opaque uri.
        if (uri.isOpaque) return

        MusicUtil.applyTranscodeMetadata(download, uri.getQueryParameter("format"), uri.getQueryParameter("maxBitRate"))
    }

    private class CachedDownload(val id: String, val uri: String)
}
