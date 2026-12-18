package io.github.jimenezgarciaca.nav4android.repository

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistInfo2
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.ResponseStatus

class ArtistRepository {
    private val albumRepository = AlbumRepository()
    private val browsingClient get() = App.getSubsonicClientInstance(false).browsingClient

    fun interface ArtistSongsCallback {
        fun onSongsCollected(songs: List<@JvmSuppressWildcards Child>)
    }

    fun getArtistAllSongs(artistId: String?, callback: ArtistSongsCallback) {
        browsingClient.getArtist(artistId).enqueueSubsonic(onFailure = {
            Log.d(TAG, "Error getting artist info")
            callback.onSongsCollected(emptyList())
        }) { response ->
            val artist = response?.artist
            val albums = artist?.albums
            if (albums.isNullOrEmpty()) {
                Log.d(TAG, "No albums found in artist response")
                callback.onSongsCollected(emptyList())
            } else {
                // Id y nombre del artista para quitar las pistas de otros en los recopilatorios.
                fetchAllAlbumSongs(albums, artistId, artist?.name, callback)
            }
        }
    }

    // Antes cada álbum se observaba con observeForever y no se quitaba el observador; el callback
    // de AlbumRepository avisa una sola vez, en el hilo principal.
    private fun fetchAllAlbumSongs(
        albums: List<AlbumID3>,
        targetArtistId: String?,
        targetArtistName: String?,
        callback: ArtistSongsCallback,
    ) {
        if (albums.isEmpty()) {
            callback.onSongsCollected(emptyList())
            return
        }

        val allSongs = ArrayList<Child>()
        var remaining = albums.size
        for (album in albums) {
            albumRepository.getAlbumTracks(album.id) { songs ->
                allSongs.addAll(songs.filter { belongsTo(it, targetArtistId, targetArtistName) })
                remaining--
                if (remaining == 0) {
                    Log.d(TAG, "All albums processed. Total songs: ${allSongs.size}")
                    callback.onSongsCollected(allSongs)
                }
            }
        }
    }

    private fun belongsTo(song: Child, artistId: String?, artistName: String?): Boolean {
        if (song.artistId != null && artistId != null && song.artistId == artistId) return true
        return song.artist != null && artistName != null && song.artist.equals(artistName, ignoreCase = true)
    }

    /**
     * Returns a LiveData that emits all tracks for the given artist once collected.
     * Internally reuses [getArtistAllSongs] for its batched album-track fetching.
     */
    fun getArtistAllTracksLive(artistId: String?): LiveData<List<Child>> {
        val result = MutableLiveData<List<Child>>()
        getArtistAllSongs(artistId) { result.postValue(it) }
        return result
    }

    fun getStarredArtists(random: Boolean, size: Int): MutableLiveData<List<ArtistID3>> {
        val starredArtists = MutableLiveData<List<ArtistID3>>(emptyList())
        App.getSubsonicClientInstance(false).albumSongListClient.getStarred2().enqueueSubsonic { response ->
            val artists = response?.starred2?.artists
            if (artists != null) getArtistInfo(pick(artists, random, size), starredArtists)
        }
        return starredArtists
    }

    fun getArtists(random: Boolean, size: Int): MutableLiveData<List<ArtistID3>> {
        val listLiveArtists = MutableLiveData<List<ArtistID3>>()
        browsingClient.getArtists().enqueueSubsonic { response ->
            if (response == null) return@enqueueSubsonic
            val artists = response.artists?.indices.orEmpty().flatMap { it.artists.orEmpty() }
            if (random) {
                getArtistInfo(pick(artists, true, size), listLiveArtists)
            } else {
                listLiveArtists.value = artists
            }
        }
        return listLiveArtists
    }

    /*
     * Method that returns essential artist information (cover, album number, etc.)
     */
    fun getArtistInfo(artists: List<ArtistID3>, list: MutableLiveData<List<ArtistID3>>) {
        if (list.value == null) list.value = emptyList()
        for (artist in artists) {
            browsingClient.getArtist(artist.id).enqueueSubsonic { response ->
                val full = response?.artist
                if (full != null) list.value = list.value.orEmpty() + full
            }
        }
    }

    fun getArtistInfo(id: String?): MutableLiveData<ArtistID3?> {
        val artist = MutableLiveData<ArtistID3?>()
        browsingClient.getArtist(id).enqueueSubsonic(onFailure = { artist.value = null }) { response ->
            artist.value = if (response != null && ResponseStatus.OK == response.status) response.artist else null
        }
        return artist
    }

    fun getArtistFullInfo(id: String?): MutableLiveData<ArtistInfo2?> {
        val artistFullInfo = MutableLiveData<ArtistInfo2?>(null)
        browsingClient.getArtistInfo2(id).enqueueSubsonic { response ->
            val info = response?.artistInfo2
            if (info != null) artistFullInfo.value = info
        }
        return artistFullInfo
    }

    fun getArtist(id: String?): MutableLiveData<ArtistID3> {
        val artist = MutableLiveData<ArtistID3>()
        browsingClient.getArtist(id).enqueueSubsonic { response ->
            val value = response?.artist
            if (value != null) artist.value = value
        }
        return artist
    }

    fun getRandomSong(artist: ArtistID3, count: Int): MutableLiveData<List<Child>> {
        val randomSongs = MutableLiveData<List<Child>>()
        browsingClient.getArtist(artist.id).enqueueSubsonic(onFailure = { Log.d(TAG, "Error getting artist info") }) { response ->
            val albums = response?.artist?.albums
            if (albums.isNullOrEmpty()) {
                Log.d(TAG, "No albums found in artist response")
                return@enqueueSubsonic
            }
            // Se toman álbumes al azar hasta reunir unas cuatro veces las canciones pedidas, para
            // barajar sobre algo más que la cuenta justa.
            val shuffled = albums.shuffled()
            var accumulated = 0
            var albumLimit = 0
            // El álbum que alcanza la cifra también entra: antes quedaba fuera y, si el primero
            // ya bastaba, no salía ninguna canción.
            while (albumLimit < shuffled.size && accumulated < count * MULTIPLIER) {
                accumulated += shuffled[albumLimit].songCount ?: 0
                albumLimit++
            }
            fetchAllAlbumSongs(shuffled.take(albumLimit), artist.id, artist.name) { songs ->
                randomSongs.value = songs.shuffled().take(count)
            }
        }
        return randomSongs
    }

    fun getTopSongs(artistName: String?, count: Int): MutableLiveData<List<Child>> {
        val topSongs = MutableLiveData<List<Child>>(emptyList())
        browsingClient.getTopSongs(artistName, count).enqueueSubsonic(onFailure = { topSongs.value = emptyList() }) { response ->
            topSongs.value = response?.topSongs?.songs.orEmpty()
        }
        return topSongs
    }

    private companion object {
        const val TAG = "ArtistRepository"
        const val MULTIPLIER = 4
    }
}
