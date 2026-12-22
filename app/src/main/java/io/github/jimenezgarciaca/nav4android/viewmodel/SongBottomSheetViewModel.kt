package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.repository.AlbumRepository
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository
import io.github.jimenezgarciaca.nav4android.repository.FavoriteRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import java.util.Date

@UnstableApi
class SongBottomSheetViewModel(application: Application) : AndroidViewModel(application) {
    private val albumRepository = AlbumRepository()
    private val artistRepository = ArtistRepository()
    private val favoriteRepository = FavoriteRepository()
    lateinit var song: Child

    fun setFavorite(context: Context) {
        val media = song
        val star = FavoriteToggle.toggle(favoriteRepository, FavoriteRegistry.Kind.SONG, media.id, media.starred != null)
        media.starred = if (star) Date() else null
        // Como antes: al marcar con red, se descarga si está activado sincronizar favoritos.
        if (star && !io.github.jimenezgarciaca.nav4android.util.NetworkUtil.isOffline() && Preferences.isStarredSyncEnabled()) {
            DownloadUtil.getDownloadTracker(context).download(MappingUtil.mapDownload(media), Download(media))
        }
    }

    val album: LiveData<AlbumID3?> get() = albumRepository.getAlbum(song.albumId)
    val artist: LiveData<ArtistID3?> get() = artistRepository.getArtist(song.artistId)
}
