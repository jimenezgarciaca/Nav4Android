package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.model.Queue
import io.github.jimenezgarciaca.nav4android.repository.AlbumRepository
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository
import io.github.jimenezgarciaca.nav4android.repository.FavoriteRepository
import io.github.jimenezgarciaca.nav4android.repository.QueueRepository
import io.github.jimenezgarciaca.nav4android.repository.SongRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.NetworkUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import java.util.Date

/** La pista que suena, su álbum y su artista, y la cola guardada (para el reproductor). */
@UnstableApi
class PlayerBottomSheetViewModel(application: Application) : AndroidViewModel(application) {
    private val songRepository = SongRepository()
    private val albumRepository = AlbumRepository()
    private val artistRepository = ArtistRepository()
    private val favoriteRepository = FavoriteRepository()
    private val _liveMedia = MutableLiveData<Child?>(null)
    private val _liveAlbum = MutableLiveData<AlbumID3?>(null)
    private val _liveArtist = MutableLiveData<ArtistID3?>(null)
    private var currentSongId: String? = null
    private var currentAlbumId: String? = null
    private var currentArtistId: String? = null

    val queueSong: LiveData<List<Queue>> by lazy { QueueRepository().getLiveQueue() }
    val liveMedia: LiveData<Child?> get() = _liveMedia
    val liveAlbum: LiveData<AlbumID3?> get() = _liveAlbum
    val liveArtist: LiveData<ArtistID3?> get() = _liveArtist

    fun setFavorite(context: Context, media: Child?) {
        media ?: return
        val star = FavoriteToggle.toggle(favoriteRepository, FavoriteRegistry.Kind.SONG, media.id, media.starred != null)
        media.starred = if (star) Date() else null
        // Como antes: al marcar con red, se descarga si está activado sincronizar favoritos.
        if (star && !NetworkUtil.isOffline() && Preferences.isStarredSyncEnabled()) {
            DownloadUtil.getDownloadTracker(context).download(MappingUtil.mapDownload(media), Download(media))
        }
    }

    fun setLiveMedia(owner: LifecycleOwner, mediaType: String?, mediaId: String?) {
        currentSongId = mediaId
        if (Constants.MEDIA_TYPE_MUSIC == mediaType && !mediaId.isNullOrEmpty()) {
            songRepository.getSong(mediaId).observe(owner) { song -> if (currentSongId == mediaId) _liveMedia.postValue(song) }
        } else {
            _liveMedia.postValue(null)
        }
    }

    /**
     * Llega en cada salto y cambio de metadatos: solo se pide el álbum si no es el que ya hay, y una
     * respuesta que llega cuando ya suena otra pista se descarta (si no, tocar el título podía abrir
     * el álbum de la pista anterior).
     */
    fun setLiveAlbum(owner: LifecycleOwner, mediaType: String?, albumId: String?) {
        val id = albumId.takeIf { Constants.MEDIA_TYPE_MUSIC == mediaType && !it.isNullOrEmpty() }
        currentAlbumId = id
        val current = _liveAlbum.value
        if (id != null && current != null && id == current.id) return
        if (current != null) _liveAlbum.postValue(null)
        id ?: return
        albumRepository.getAlbum(id).observe(owner) { album -> if (currentAlbumId == id) _liveAlbum.value = album }
    }

    /** Igual que setLiveAlbum, para el artista. */
    fun setLiveArtist(owner: LifecycleOwner, mediaType: String?, artistId: String?) {
        val id = artistId.takeIf { Constants.MEDIA_TYPE_MUSIC == mediaType && !it.isNullOrEmpty() }
        currentArtistId = id
        val current = _liveArtist.value
        if (id != null && current != null && id == current.id) return
        if (current != null) _liveArtist.postValue(null)
        id ?: return
        artistRepository.getArtist(id).observe(owner) { artist -> if (currentArtistId == id) _liveArtist.value = artist }
    }
}
