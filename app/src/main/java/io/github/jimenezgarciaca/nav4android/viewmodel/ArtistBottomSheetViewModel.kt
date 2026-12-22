package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository
import io.github.jimenezgarciaca.nav4android.repository.FavoriteRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import java.util.Date

class ArtistBottomSheetViewModel(application: Application) : AndroidViewModel(application) {
    private val artistRepository = ArtistRepository()
    private val favoriteRepository = FavoriteRepository()
    private var allTracks: LiveData<List<Child>>? = null

    var artist: ArtistID3? = null
        set(value) {
            field = value
            allTracks = null // otra caché para otro artista
        }

    /** Todas las pistas del artista, pedidas una sola vez por artista. */
    val artistAllTracks: LiveData<List<Child>>
        get() = allTracks ?: artistRepository.getArtistAllTracksLive(artist?.id).also { allTracks = it }

    fun setFavorite() {
        val a = artist ?: return
        val star = FavoriteToggle.toggle(favoriteRepository, FavoriteRegistry.Kind.ARTIST, a.id, a.starred != null)
        a.starred = if (star) Date() else null
    }
}
