package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.repository.DirectoryRepository
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.MusicFolder
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import java.text.Collator

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val directoryRepository = DirectoryRepository()
    private val playlistRepository = PlaylistRepository()
    private val musicFolders = MutableLiveData<List<MusicFolder>?>(null)
    private val _allPlaylists = MutableLiveData<List<Playlist>?>(null)

    fun getMusicFolders(owner: LifecycleOwner): LiveData<List<MusicFolder>?> {
        if (musicFolders.value == null) {
            directoryRepository.getMusicFolders().observe(owner) { musicFolders.postValue(it) }
        }
        return musicFolders
    }

    /** Todas las listas, por nombre. Se cargan con refreshAllPlaylists (al mostrar la Biblioteca). */
    val allPlaylists: LiveData<List<Playlist>?> get() = _allPlaylists

    fun refreshAllPlaylists(owner: LifecycleOwner) {
        playlistRepository.getPlaylists(false, -1).observe(owner) { playlists ->
            if (playlists == null) return@observe
            val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
            _allPlaylists.postValue(playlists.sortedWith { a, b -> collator.compare(a.name.orEmpty(), b.name.orEmpty()) })
        }
    }
}
