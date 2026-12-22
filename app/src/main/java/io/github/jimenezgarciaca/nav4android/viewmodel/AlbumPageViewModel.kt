package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.repository.AlbumRepository
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository
import io.github.jimenezgarciaca.nav4android.repository.FavoriteRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumInfo
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import java.util.Date

class AlbumPageViewModel(application: Application) : AndroidViewModel(application) {
    private val albumRepository = AlbumRepository()
    private val artistRepository = ArtistRepository()
    private val favoriteRepository = FavoriteRepository()
    private var albumId: String? = null
    private var artistId: String? = null

    val album = MutableLiveData<AlbumID3?>(null)
    var albumSongLiveList: LiveData<List<Child>> = MutableLiveData()
        private set

    fun setAlbum(owner: LifecycleOwner, value: AlbumID3) {
        albumId = value.id
        // setValue y no postValue: el ViewModel es de la actividad y, con postValue, la página
        // nueva pintaba primero el álbum anterior.
        album.value = value
        artistId = value.artistId
        albumSongLiveList = albumRepository.getAlbumTracks(albumId)
        albumRepository.getAlbum(value.id).observe(owner) { full -> if (full != null) album.value = full }
    }

    fun setFavorite() {
        val current = album.value ?: return
        val star = FavoriteToggle.toggle(favoriteRepository, FavoriteRegistry.Kind.ALBUM, current.id, current.starred != null)
        current.starred = if (star) Date() else null
        album.postValue(current)
    }

    val artist: LiveData<ArtistID3?> get() = artistRepository.getArtistInfo(artistId)

    private var albumInfoLive: LiveData<AlbumInfo>? = null
    private var albumInfoFor: String? = null

    /** Una sola consulta por álbum: la pantalla lo lee en cada redibujado. */
    val albumInfo: LiveData<AlbumInfo>
        get() {
            val cached = albumInfoLive
            if (cached != null && albumInfoFor == albumId) return cached
            return albumRepository.getAlbumInfo(albumId).also { albumInfoLive = it; albumInfoFor = albumId }
        }
}
