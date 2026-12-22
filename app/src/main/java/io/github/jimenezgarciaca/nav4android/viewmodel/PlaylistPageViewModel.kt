package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist

@UnstableApi
class PlaylistPageViewModel(application: Application) : AndroidViewModel(application) {
    private val playlistRepository = PlaylistRepository()
    private val playlistUpdateObserver = Observer<Boolean> { needsRefresh ->
        if (needsRefresh == true && playlist != null) refreshSongs()
    }
    private var reportedGonePlaylistId: String? = null
    private var fetchSequence = 0
    private val songLiveList = MutableLiveData<List<Child>?>()
    private val _playlistMissingEvent = MutableLiveData<Boolean>()

    init {
        playlistRepository.getPlaylistUpdateTrigger().observeForever(playlistUpdateObserver)
    }

    override fun onCleared() {
        super.onCleared()
        playlistRepository.getPlaylistUpdateTrigger().removeObserver(playlistUpdateObserver)
    }

    val playlistMissingEvent: LiveData<Boolean> get() = _playlistMissingEvent

    fun clearPlaylistMissingEvent() {
        _playlistMissingEvent.value = false
    }

    val playlistSongLiveList: LiveData<List<Child>?>
        get() {
            if (songLiveList.value == null && playlist != null) refreshSongs()
            return songLiveList
        }

    /** La lista tal como está, sin pedirla. */
    fun songs(): LiveData<List<Child>?> = songLiveList

    fun refreshSongs() {
        val forPlaylist = playlist?.id ?: return
        val sequence = ++fetchSequence
        val remote = playlistRepository.getPlaylistSongs(forPlaylist, true) { playlistMissing(forPlaylist) }
        remote.observeForever(object : Observer<List<Child>?> {
            override fun onChanged(value: List<Child>?) {
                remote.removeObserver(this)
                // Se descarta la respuesta de una lista que la página ya ha dejado, y la de una
                // petición superada por otra más nueva, salvo que la página no tenga ninguna lista.
                if (playlist?.id != forPlaylist) return
                val movedPast = sequence != fetchSequence
                if (value == null) {
                    if (!movedPast && songLiveList.value == null) playlistMissing(forPlaylist)
                    return
                }
                if (movedPast && songLiveList.value != null) return
                songLiveList.value = value
            }
        })
    }

    /**
     * El servidor dice que la lista ya no existe. Solo si esta sigue siendo la lista abierta y una
     * vez por setPlaylist, porque cada petición en curso lo puede volver a decir.
     */
    private fun playlistMissing(playlistId: String) {
        if (playlist?.id == playlistId && playlistId != reportedGonePlaylistId) {
            reportedGonePlaylistId = playlistId
            _playlistMissingEvent.value = true
        }
    }

    var playlist: Playlist? = null
        set(value) {
            val different = field == null || field?.id != value?.id
            field = value
            reportedGonePlaylistId = null
            if (different) {
                songLiveList.value = null // fuera la lista anterior en el acto
                _playlistMissingEvent.value = false
            }
        }

    private var keptSynced: LiveData<Boolean>? = null
    private var keptSyncedFor: String? = null

    /** Una sola consulta por lista: la pantalla lo lee en cada redibujado. */
    fun isKeptSynced(): LiveData<Boolean> {
        val id = playlist?.id ?: return MutableLiveData(false)
        keptSynced?.let { if (keptSyncedFor == id) return it }
        return playlistRepository.isKeptSynced(id).also { keptSynced = it; keptSyncedFor = id }
    }

    fun setKeptSynced(kept: Boolean): Boolean {
        val p = playlist ?: return false
        playlistRepository.insertIfAbsent(p)
        return playlistRepository.setKeptSynced(p.id, kept)
    }

    fun updateLastPlayed(playlistId: String?) = playlistRepository.updateLastPlayed(playlistId)
}
