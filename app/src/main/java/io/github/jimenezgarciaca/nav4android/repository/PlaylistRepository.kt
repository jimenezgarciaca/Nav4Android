package io.github.jimenezgarciaca.nav4android.repository

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.PinnedPlaylist
import io.github.jimenezgarciaca.nav4android.model.PlaylistSong
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.subsonic.models.ResponseStatus
import io.github.jimenezgarciaca.nav4android.subsonic.models.SubsonicResponse
import io.github.jimenezgarciaca.nav4android.util.DownloadRepair
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

// Abierta para que las pruebas sustituyan la lectura de canciones.
open class PlaylistRepository {
    private val pinnedPlaylistDao by lazy { AppDatabase.getInstance().pinnedPlaylistDao() }
    private val playlistDao by lazy { AppDatabase.getInstance().playlistDao() }
    private val playlistSongDao by lazy { AppDatabase.getInstance().playlistSongDao() }
    private val syncedPlaylistDao by lazy { AppDatabase.getInstance().syncedPlaylistDao() }
    private val playlistClient get() = App.getSubsonicClientInstance(false).playlistClient

    fun getPlaylistUpdateTrigger(): LiveData<Boolean> = playlistUpdateTrigger

    fun notifyPlaylistChanged() {
        playlistUpdateTrigger.postValue(true)
        refreshAllPlaylists()
    }

    private fun handleMissingPlaylist(id: String?, onMissing: Runnable?) {
        Thread {
            if (id != null) {
                // Must delete dependent records first to avoid foreign key constraint violations
                playlistSongDao.deleteForPlaylist(id)
                pinnedPlaylistDao.unpin(id)
                Preferences.getServer()?.let { syncedPlaylistDao.remove(id, it) }
                playlistDao.deleteById(id)
            }
            if (onMissing != null) Handler(Looper.getMainLooper()).post(onMissing)
            refreshAllPlaylists()
        }.start()
    }

    @Suppress("UNUSED_PARAMETER")
    fun getAllPlaylists(owner: LifecycleOwner?): LiveData<List<Playlist>> {
        refreshAllPlaylists()
        return allPlaylistsLiveData
    }

    fun refreshAllPlaylists() {
        playlistClient.getPlaylists().enqueueSubsonic { response ->
            val list = response?.playlists ?: return@enqueueSubsonic
            val playlists = list.playlists.orEmpty()
            allPlaylistsLiveData.postValue(playlists)
            cacheAllPlaylists(playlists)
        }
    }

    private fun cacheAllPlaylists(playlists: List<Playlist>) {
        Thread {
            // Remove playlists from DB that are not in the new list
            val remoteIds = playlists.mapTo(HashSet()) { it.id }
            val server = Preferences.getServer()
            for (cached in playlistDao.getAllSync()) {
                if (cached.id !in remoteIds) {
                    playlistSongDao.deleteForPlaylist(cached.id)
                    pinnedPlaylistDao.unpin(cached.id)
                    if (server != null) syncedPlaylistDao.remove(cached.id, server)
                    playlistDao.delete(cached)
                }
            }
            playlistDao.insertAll(playlists)
            Log.d(TAG, "Cached ${playlists.size} playlists to local DB.")
        }.start()
    }

    fun getPlaylists(random: Boolean, size: Int): MutableLiveData<List<Playlist>> {
        // No initial value. An empty list delivered before the request answers makes a caller that
        // hides a section on an empty list blank it on every refresh, and leaves it blank for good
        // when the request fails, because neither failure path below posts anything.
        val listLivePlaylists = MutableLiveData<List<Playlist>>()
        playlistClient.getPlaylists().enqueueSubsonic { response ->
            val playlists = response?.playlists?.playlists ?: return@enqueueSubsonic
            cacheAllPlaylists(playlists)
            listLivePlaylists.value = pick(playlists, random, size)
        }
        return listLivePlaylists
    }

    fun getSortedPlaylists(sortOrder: String?): LiveData<List<Playlist>> = playlistDao.getSortedPlaylists(sortOrder)

    fun getSortedPlaylistsPreview(sortOrder: String?, limit: Int): LiveData<List<Playlist>> =
        playlistDao.getSortedPlaylistsPreview(sortOrder, limit)

    open fun getPlaylistSongs(id: String?): MutableLiveData<List<Child>?> = getPlaylistSongs(id, true)

    /**
     * @param allowCache whether a locally cached copy may stand in when the server cannot be
     *                   reached. A caller that writes the list back must pass false, the cache is a
     *                   snapshot, and saving it would delete whatever has been added since it was
     *                   written.
     */
    fun getPlaylistSongs(id: String?, allowCache: Boolean): MutableLiveData<List<Child>?> =
        getPlaylistSongs(id, allowCache, null)

    /**
     * @param onMissing run on the main thread when the server says the playlist does not exist,
     *                  after its local rows are gone; that case publishes null as well, before
     *                  the runnable runs. Every other failure publishes null, except a transport
     *                  failure with allowCache, which publishes the cached list, or nothing when
     *                  there is none.
     */
    fun getPlaylistSongs(id: String?, allowCache: Boolean, onMissing: Runnable?): MutableLiveData<List<Child>?> {
        val listLivePlaylistSongs = MutableLiveData<List<Child>?>()
        playlistClient.getPlaylist(id).enqueueSubsonic(onFailure = {
            if (allowCache) fetchCachedPlaylistSongs(id, listLivePlaylistSongs) else listLivePlaylistSongs.value = null
        }) { response ->
            val playlist = response?.playlist
            if (playlist != null) {
                val songs = playlist.entries.orEmpty()
                listLivePlaylistSongs.value = songs
                // The cache thread iterates its list while the editor may be removing from the one
                // just published, so it gets a copy.
                cachePlaylistSongs(playlist, ArrayList(songs))
            } else {
                if (isNotFound(response)) handleMissingPlaylist(id, onMissing)
                listLivePlaylistSongs.value = null
            }
        }
        return listLivePlaylistSongs
    }

    // Subsonic Standard Error Code 70: The requested data was not found.
    private fun isNotFound(response: SubsonicResponse?): Boolean = response?.error?.code == 70

    private fun cachePlaylistSongs(playlist: Playlist, songs: List<Child>) {
        Thread {
            val playlistId = playlist.id
            // playlist_song has a foreign key to playlist.id, so the playlist row must exist before
            // its songs are inserted. The single-playlist endpoint (used by deep links) does not go
            // through cacheAllPlaylists, so the row is ensured here, before the early returns.
            playlistDao.insertIfAbsent(playlist)
            // insertIfAbsent leaves an existing row alone, so this response's visibility would be
            // thrown away whenever the row already exists. The write paths read this column, so
            // the value this response carried is written back on its own.
            playlistDao.updateVisibility(playlistId, playlist.universal)
            val cached = playlistSongDao.getSongsForPlaylistSync(playlistId)
            if (songs.isEmpty()) {
                if (cached.isNotEmpty()) playlistSongDao.deleteForPlaylist(playlistId)
                return@Thread
            }

            // If sizes match, assume no change to avoid an expensive deep equality check.
            if (cached.size == songs.size) return@Thread

            val playlistSongs = songs.map { PlaylistSong(playlistId, it) }
            playlistSongDao.deleteForPlaylist(playlistId)
            playlistSongDao.insertAll(playlistSongs)
            Log.d(TAG, "Cached ${playlistSongs.size} songs for a playlist")
        }.start()
    }

    private fun fetchCachedPlaylistSongs(playlistId: String?, liveData: MutableLiveData<List<Child>?>) {
        Thread {
            val cached = playlistSongDao.getSongsForPlaylistSync(playlistId)
            if (cached.isNotEmpty()) {
                val songs = cached.map { ps ->
                    Child(ps.id).apply {
                        title = ps.title
                        artist = ps.artist
                        album = ps.album
                        track = ps.track
                        coverArtId = ps.coverArtId
                        duration = ps.duration
                        albumId = ps.albumId
                        artistId = ps.artistId
                    }
                }
                liveData.postValue(songs)
            }
        }.start()
    }

    fun getPlaylist(id: String?): MutableLiveData<Playlist?> {
        val playlistLiveData = MutableLiveData<Playlist?>()
        playlistClient.getPlaylist(id).enqueueSubsonic(onFailure = { playlistLiveData.value = null }) { response ->
            val playlist = response?.playlist
            if (playlist == null && isNotFound(response)) handleMissingPlaylist(id, null)
            playlistLiveData.value = playlist
        }
        return playlistLiveData
    }

    interface AddToPlaylistCallback {
        fun onSuccess()
        fun onFailure()
        fun onAllSkipped()
    }

    interface PlaylistActionCallback {
        fun onSuccess()
        fun onFailure()

        fun onEmptied() {
            onFailure()
        }
    }

    /**
     * @param playlistVisibilityIsPublic true when the user marked the playlist public with the
     *                                   chooser switch. Anything else falls back to the playlist's
     *                                   cached visibility. The switch marks a playlist public and
     *                                   never sends false, because false is not a safe value to
     *                                   send.
     */
    @JvmOverloads
    fun addSongToPlaylist(
        playlistId: String?,
        songsId: ArrayList<String>,
        playlistVisibilityIsPublic: Boolean?,
        callback: AddToPlaylistCallback? = null,
    ) {
        if (songsId.isEmpty()) {
            callback?.onAllSkipped()
            return
        }
        Thread {
            val isPublic = if (playlistVisibilityIsPublic == true) true else visibilityToSend(playlistId)
            playlistClient.updatePlaylist(playlistId, null, isPublic, songsId, null)
                .enqueue(editCallback(callback))
        }.start()
    }

    /**
     * The visibility to send with a write, or null to send none at all. True only when the server
     * has said this playlist is public.
     *
     * Servers split two ways on an absent public parameter. One group reads the parameter's value,
     * so leaving it out leaves the visibility alone. The other never acts on what the value says,
     * making the playlist public whenever the parameter arrives and private when it does not. So
     * false is never sent, and true is sent whenever the playlist is known to be public, since on
     * the second group leaving it out would make that playlist private. A literal true published
     * every private playlist that was edited, which is what this exists to stop.
     *
     * The value is the one the server last reported, held in the cached playlist row, which the
     * full playlist list refreshes on every load. It touches the database, so callers have to be
     * off the main thread.
     */
    private fun visibilityToSend(playlistId: String?): Boolean? =
        if (playlistDao.isPlaylistPublic(playlistId) == true) true else null

    fun removeSongFromPlaylist(playlistId: String?, index: Int, callback: AddToPlaylistCallback?) {
        val indexes = arrayListOf(index)
        Thread {
            playlistClient.updatePlaylist(playlistId, null, visibilityToSend(playlistId), null, indexes)
                .enqueue(editCallback(callback))
        }.start()
    }

    private fun editCallback(callback: AddToPlaylistCallback?): Callback<ApiResponse> = object : Callback<ApiResponse> {
        override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
            if (isAccepted(response)) {
                notifyPlaylistChanged()
                callback?.onSuccess()
            } else {
                callback?.onFailure()
            }
        }

        override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
            callback?.onFailure()
        }
    }

    fun createPlaylist(playlistId: String?, name: String?, songsId: ArrayList<String>?, callback: PlaylistActionCallback?) {
        playlistClient.createPlaylist(playlistId, name, songsId).enqueue(resultHandler(callback))
    }

    fun updatePlaylist(playlistId: String?, name: String?, songsId: ArrayList<String>?, callback: PlaylistActionCallback?) {
        Thread {
            playlistClient.updatePlaylist(playlistId, name, visibilityToSend(playlistId), null, null)
                .enqueue(object : Callback<ApiResponse> {
                    override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                        if (isAccepted(response)) {
                            updateLocalPlaylistName(playlistId, name)
                            replacePlaylistSongs(playlistId, songsId, callback)
                        } else {
                            callback?.onFailure()
                        }
                    }

                    override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
                        callback?.onFailure()
                    }
                })
        }.start()
    }

    private fun resultHandler(callback: PlaylistActionCallback?): Callback<ApiResponse> = object : Callback<ApiResponse> {
        override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
            if (isAccepted(response)) {
                notifyPlaylistChanged()
                callback?.onSuccess()
            } else {
                callback?.onFailure()
            }
        }

        override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
            callback?.onFailure()
        }
    }

    /**
     * Known limitation: the rename runs first and is not undone when the contents fail, so such a
     * save leaves the playlist renamed while reporting failure. The rename also writes the new
     * name to the local database, so the app's own playlist lists show the new name while the
     * open page still shows the old one.
     *
     * The failure path deliberately does not refresh, a reload through the server that just failed
     * can itself come back as an HTTP error, which this app reports as the playlist being gone and
     * closes the page. The success paths do refresh.
     */
    private fun replacePlaylistSongs(playlistId: String?, songsId: ArrayList<String>?, callback: PlaylistActionCallback?) {
        if (songsId.isNullOrEmpty()) {
            notifyPlaylistChanged()
            callback?.onSuccess()
            return
        }
        playlistClient.createPlaylist(playlistId, null, songsId).enqueue(resultHandler(callback))
    }

    private fun updateLocalPlaylistName(id: String?, newName: String?) {
        Thread { playlistDao.updateName(id, newName) }.start()
    }

    fun updateLastPlayed(playlistId: String?) {
        Thread { playlistDao.updateLastPlayed(playlistId, System.currentTimeMillis()) }.start()
    }

    fun pin(id: String?) {
        if (id == null) return
        Thread { pinnedPlaylistDao.pin(id) }.start()
    }

    fun unpin(id: String?) {
        if (id == null) return
        Thread { pinnedPlaylistDao.unpin(id) }.start()
    }

    // Keyed by the server URL, not the server id preference, which only one of the two login screens writes.
    fun isKeptSynced(id: String?): LiveData<Boolean> {
        val server = Preferences.getServer()
        if (server == null || id == null) return MutableLiveData(false)
        return syncedPlaylistDao.isSynced(id, server)
    }

    /** Returns false, and writes nothing, when there is no server address to key the flag by. */
    fun setKeptSynced(id: String?, kept: Boolean): Boolean {
        val server = Preferences.getServer()
        if (server == null || id == null) {
            Log.w(TAG, "No server address in use, keep synced not saved")
            return false
        }
        // One writer thread keeps a fast on then off in order.
        SYNCED_WRITES.execute {
            if (kept) syncedPlaylistDao.add(id, server) else syncedPlaylistDao.remove(id, server)
        }
        return true
    }

    // Never from the cache, a stale copy would miss exactly the tracks this exists to catch, so offline this does nothing.
    fun syncKeptPlaylists(context: Context) {
        val server = Preferences.getServer()
        if (server == null || !DownloadRepair.isUserAuthenticated()) return
        // Once per server per app open, and a failed fetch hands the gate back so an offline open does not spend it.
        if (server == keptSyncRanFor) return
        keptSyncRanFor = server
        Thread {
            val kept = syncedPlaylistDao.getAllSynced(server)
            if (kept.isEmpty()) return@Thread

            Handler(Looper.getMainLooper()).post {
                for (playlist in kept) {
                    val songs = getPlaylistSongs(playlist.id, false)
                    songs.observeForever(object : Observer<List<Child>?> {
                        override fun onChanged(value: List<Child>?) {
                            songs.removeObserver(this)
                            if (value == null) {
                                keptSyncRanFor = null
                                return
                            }
                            DownloadUtil.downloadMissing(context, value, playlist.id, playlist.name) { }
                        }
                    })
                }
            }
        }.start()
    }

    fun deletePlaylist(playlistId: String?, callback: PlaylistActionCallback?) {
        playlistClient.deletePlaylist(playlistId).enqueue(object : Callback<ApiResponse> {
            override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                if (isAccepted(response)) {
                    val server = Preferences.getServer()
                    Thread {
                        playlistSongDao.deleteForPlaylist(playlistId)
                        if (server != null && playlistId != null) syncedPlaylistDao.remove(playlistId, server)
                        playlistDao.deleteById(playlistId)
                    }.start()
                    notifyPlaylistChanged()
                    callback?.onSuccess()
                } else {
                    callback?.onFailure()
                }
            }

            override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
                callback?.onFailure()
            }
        })
    }

    fun getPinnedPlaylists(): LiveData<List<PinnedPlaylist>> = pinnedPlaylistDao.getAllPinnedIds()

    /**
     * Makes sure a playlist has a cached row without touching one that is already there. A replace
     * would overwrite every column of an existing row, and pinning has no business rewriting a row
     * it did not fetch.
     */
    fun insertIfAbsent(playlist: Playlist) {
        Thread { playlistDao.insertIfAbsent(playlist) }.start()
    }

    fun delete(playlist: Playlist) {
        Thread { playlistDao.delete(playlist) }.start()
    }

    fun updatePinnedPlaylists() {
        Thread {
            val pinned = playlistDao.getAllSync()
            if (pinned.isEmpty()) return@Thread
            playlistClient.getPlaylists().enqueueSubsonic { response ->
                val remotes = response?.playlists?.playlists ?: return@enqueueSubsonic
                Thread {
                    val byId = remotes.associateBy { it.id }
                    for (p in pinned) {
                        val r = byId[p.id] ?: continue
                        p.name = r.name
                        p.songCount = r.songCount
                        p.duration = r.duration
                        p.coverArtId = r.coverArtId
                        playlistDao.insert(p)
                    }
                }.start()
            }
        }.start()
    }

    companion object {
        private const val TAG = "PlaylistRepository"
        private val playlistUpdateTrigger = MutableLiveData<Boolean>()
        private val allPlaylistsLiveData = MutableLiveData<List<Playlist>>()
        private val SYNCED_WRITES: ExecutorService = Executors.newSingleThreadExecutor()

        @Volatile
        private var keptSyncRanFor: String? = null

        @JvmStatic
        fun resetKeptSync() {
            keptSyncRanFor = null
        }

        /**
         * Subsonic reports a refusal as HTTP 200 carrying a failed status, so the status line on
         * its own reads a refusal as a success.
         */
        @JvmStatic
        @VisibleForTesting
        fun isAccepted(response: Response<ApiResponse>): Boolean {
            if (!response.isSuccessful) return false
            return ResponseStatus.OK == response.body()?.subsonicResponse?.status
        }
    }
}
