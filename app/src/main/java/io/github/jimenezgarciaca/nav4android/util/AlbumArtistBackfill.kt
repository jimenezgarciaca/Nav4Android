package io.github.jimenezgarciaca.nav4android.util

import android.util.Log
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.database.dao.DownloadDao
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ResponseStatus
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fills in the album artist for downloads that were stored before the app kept one. An album id is
 * unique only within one server, so the title has to agree as well as the id, and an album is
 * filled only when every unfilled row under that id agrees or not at all. Same title under the same
 * id on two servers is still not separable.
 */
@UnstableApi
object AlbumArtistBackfill {
    private const val TAG = "AlbumArtistBackfill"

    // Subsonic error code for data not found.
    private const val DATA_NOT_FOUND = 70

    private const val ABORT_AFTER_FAILURES = 3

    private const val MAX_ATTEMPTS = 3

    private const val BATCH_SIZE = 50

    private val RUNNING = AtomicBoolean(false)

    private val ASKED_THIS_PROCESS = AtomicBoolean(false)

    @JvmStatic
    fun backfillIfNeeded() {
        if (!RUNNING.compareAndSet(false, true)) return

        Thread({
            try {
                backfill()
            } catch (exception: Exception) {
                ASKED_THIS_PROCESS.set(false)
                Log.w(TAG, "Album artist backfill failed", exception)
            } finally {
                RUNNING.set(false)
            }
        }, "AlbumArtistBackfill").start()
    }

    private fun backfill() {
        // Not in backfillIfNeeded: reaching this opens the database, and that caller is the main thread.
        val schemaVersion = AppDatabase.getInstance().openHelper.readableDatabase.version

        if (Preferences.getBackfilledAlbumArtistVersion() == schemaVersion) return

        // Zeroed before the stamp moves, so a write that only half lands gives extra passes and never fewer.
        if (Preferences.getAlbumArtistAttemptsVersion() != schemaVersion) {
            Preferences.setAlbumArtistAttempts(0)
            Preferences.setAlbumArtistAttemptsVersion(schemaVersion)
        }

        if (!isUserAuthenticated()) return

        val downloadDao = AppDatabase.getInstance().downloadDao()

        // DownloadRepair runs beside this one and can still be restoring, so an empty table says nothing yet.
        val downloadedAtStart = downloadDao.countDownloaded()

        if (downloadedAtStart == 0) return

        val albumIds = downloadDao.getAlbumIdsWithoutAlbumArtist()

        // MainActivity has no configChanges, so turning the screen recreates it and calls this again.
        if (!ASKED_THIS_PROCESS.compareAndSet(false, true)) return

        // Resolved once, so switching servers mid pass cannot retarget the remaining albums.
        val subsonic = App.getSubsonicClientInstance(false)

        val batch = ArrayList<Album>()
        var filled = 0
        var consecutiveFailures = 0
        var retryLater = false

        try {
            for (albumId in albumIds) {
                if (!isUserAuthenticated()) {
                    retryLater = true
                    break
                }

                val album: AlbumID3? = try {
                    fetchAlbum(subsonic, albumId).also { consecutiveFailures = 0 }
                } catch (exception: Exception) {
                    // Anything thrown counts, since a body this cannot parse is one album and not the library.
                    if (++consecutiveFailures < ABORT_AFTER_FAILURES) {
                        Log.w(TAG, "Skipped album $albumId", exception)
                        continue
                    }
                    retryLater = true
                    Log.w(TAG, "Stopped the backfill, $consecutiveFailures failures in a row", exception)
                    break
                }

                if (album == null) continue

                val albumArtist = albumArtistOf(album)
                if (albumArtist.isNullOrBlank()) continue

                val albumTitle = album.name
                if (albumTitle.isNullOrBlank()) {
                    Log.w(TAG, "Skipped album $albumId: the server answered without a name")
                    continue
                }

                batch.add(Album(albumId, albumTitle, albumArtist))

                if (batch.size >= BATCH_SIZE) filled += flush(downloadDao, batch)
            }
        } finally {
            filled += flush(downloadDao, batch)
            Log.d(TAG, "Filled the album artist on $filled of ${albumIds.size} albums")
        }

        // The walk goes back, or a process outliving the outage would sit on a stale library.
        if (retryLater) {
            ASKED_THIS_PROCESS.set(false)
            return
        }

        // A table that changed size under the walk counts as unfinished, since the last look at it is
        // a snapshot of something still moving, and retiring on it would strand whatever lands next.
        val unfinished = downloadDao.countDownloaded() != downloadedAtStart ||
            downloadDao.getAlbumIdsWithoutAlbumArtist().isNotEmpty()

        if (unfinished) {
            val attempts = Preferences.getAlbumArtistAttempts() + 1
            Preferences.setAlbumArtistAttempts(attempts)
            if (attempts < MAX_ATTEMPTS) return
        }

        Preferences.setAlbumArtistBackfilled(schemaVersion)
    }

    /** Only where it is still missing, so a download made during the pass keeps what it arrived with. */
    private fun flush(downloadDao: DownloadDao, batch: MutableList<Album>): Int {
        if (batch.isEmpty()) return 0
        var filled = 0
        AppDatabase.getInstance().runInTransaction {
            for (album in batch) {
                val elsewhere = downloadDao.countUnfilledUnderAnotherTitle(album.id, album.title)
                if (elsewhere > 0) {
                    Log.w(TAG, "Left album ${album.id} alone, $elsewhere unfilled rows under it are not filed as ${album.title}")
                    continue
                }
                if (downloadDao.setAlbumArtist(album.id, album.title, album.artist) > 0) {
                    filled++
                    continue
                }
                Log.w(TAG, "Album ${album.id} changed no row as ${album.title}")
            }
        }
        batch.clear()
        return filled
    }

    private class Album(val id: String, val title: String, val artist: String)

    @Throws(IOException::class)
    private fun fetchAlbum(subsonic: Subsonic, albumId: String): AlbumID3? {
        val response = subsonic.browsingClient.getAlbum(albumId).execute()

        if (!response.isSuccessful) {
            throw IOException("getAlbum for $albumId returned HTTP ${response.code()}")
        }

        val body = response.body() ?: throw IOException("getAlbum for $albumId returned an empty body")

        val subsonicResponse = body.subsonicResponse

        if (ResponseStatus.FAILED == subsonicResponse.status) {
            val error = subsonicResponse.error
            val code = error?.code ?: throw IOException("getAlbum for $albumId failed without an error code")

            // Only this album is gone. Anything else answers the same for every album, so it counts.
            if (code == DATA_NOT_FOUND) return null

            throw IOException("getAlbum for $albumId failed with $code ${error.message}")
        }

        return subsonicResponse.album ?: throw IOException("getAlbum for $albumId succeeded without an album")
    }

    /** The album artist under its OpenSubsonic name where the server sends that, and the classic one otherwise. */
    private fun albumArtistOf(album: AlbumID3): String? {
        val displayArtist = album.displayArtist
        if (!displayArtist.isNullOrBlank()) return displayArtist
        return album.artist
    }

    private fun isUserAuthenticated(): Boolean =
        Preferences.getPassword() != null || (Preferences.getToken() != null && Preferences.getSalt() != null)
}
