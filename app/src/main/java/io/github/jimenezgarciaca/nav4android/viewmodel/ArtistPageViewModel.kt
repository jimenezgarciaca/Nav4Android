package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository
import io.github.jimenezgarciaca.nav4android.repository.FavoriteRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistInfo2
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistWithAlbumsID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import java.util.Date
import java.util.Locale

class ArtistPageViewModel(application: Application) : AndroidViewModel(application) {
    private val artistRepository = ArtistRepository()
    private val favoriteRepository = FavoriteRepository()
    private val _appearsOn = MutableLiveData<List<AlbumID3>?>()
    private val _mapOfAlbums = MutableLiveData<Map<String, List<AlbumID3>>?>()

    var artist: ArtistID3? = null
        set(value) {
            field = value
            // El ViewModel es de la actividad: se vacían los álbumes del artista anterior para no
            // mostrarlos mientras carga este, ni quedarse con ellos si la carga falla.
            _mapOfAlbums.value = null
            _appearsOn.value = null
        }

    val mapOfAlbums: LiveData<Map<String, List<AlbumID3>>?> get() = _mapOfAlbums
    val appearsOn: LiveData<List<AlbumID3>?> get() = _appearsOn

    fun fetchCategorizedAlbums(owner: LifecycleOwner) {
        val artistId = artist?.id ?: return
        artistRepository.getArtist(artistId).observe(owner) { full ->
            if (full !is ArtistWithAlbumsID3) return@observe
            val all = full.albums?.sortedByDescending { it.year }
            if (all == null) {
                _mapOfAlbums.value = emptyMap()
                _appearsOn.value = emptyList()
                return@observe
            }
            val (own, others) = all.partition { it.artistId == artistId }
            _mapOfAlbums.value = own.groupBy(::sectionType)
            _appearsOn.value = others
        }
    }

    fun getArtistInfo(id: String?): LiveData<ArtistInfo2?> = artistRepository.getArtistFullInfo(id)

    private var topSongs: LiveData<List<Child>>? = null
    private var topSongsFor: String? = null

    /** Una sola consulta por artista: la pantalla lo lee en cada redibujado. */
    val artistTopSongList: LiveData<List<Child>>
        get() {
            val name = artist?.name
            topSongs?.let { if (topSongsFor == name) return it }
            return artistRepository.getTopSongs(name, 20).also { topSongs = it; topSongsFor = name }
        }

    val artistShuffleList: LiveData<List<Child>>
        get() = artist?.let { artistRepository.getRandomSong(it, 50) } ?: MutableLiveData(emptyList())

    fun setFavorite() {
        val a = artist ?: return
        val star = FavoriteToggle.toggle(favoriteRepository, FavoriteRegistry.Kind.ARTIST, a.id, a.starred != null)
        a.starred = if (star) Date() else null
    }

    companion object {
        /** La sección de un álbum, nunca vacía: el tipo de publicación o, si no hay, por número de pistas. */
        @JvmStatic
        fun sectionType(album: AlbumID3): String {
            val releaseType = album.releaseTypes?.firstOrNull()?.trim()?.lowercase(Locale.ROOT)
            if (!releaseType.isNullOrEmpty()) return releaseType
            val songCount = album.songCount ?: 0
            return when {
                songCount >= 8 -> "album"
                songCount <= 2 -> "single"
                else -> "ep"
            }
        }
    }
}
