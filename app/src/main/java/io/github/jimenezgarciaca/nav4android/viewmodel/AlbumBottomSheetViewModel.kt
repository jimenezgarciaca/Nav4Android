package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.repository.AlbumRepository
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository
import io.github.jimenezgarciaca.nav4android.repository.FavoriteRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import java.util.Date

class AlbumBottomSheetViewModel(application: Application) : AndroidViewModel(application) {
    private val albumRepository = AlbumRepository()
    private val artistRepository = ArtistRepository()
    private val favoriteRepository = FavoriteRepository()
    lateinit var album: AlbumID3

    val artist: LiveData<ArtistID3?> get() = artistRepository.getArtist(album.artistId)
    val albumTracks: MutableLiveData<List<Child>> get() = albumRepository.getAlbumTracks(album.id)

    fun setFavorite() {
        val star = FavoriteToggle.toggle(favoriteRepository, FavoriteRegistry.Kind.ALBUM, album.id, album.starred != null)
        album.starred = if (star) Date() else null
    }
}
