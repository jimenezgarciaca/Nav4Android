package io.github.jimenezgarciaca.nav4android.repository

import android.util.Log
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumInfo
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import java.util.function.Consumer

class AlbumRepository {
    private val listClient get() = App.getSubsonicClientInstance(false).albumSongListClient
    private val browsingClient get() = App.getSubsonicClientInstance(false).browsingClient

    /** Álbumes de un género (getAlbumList2 type=byGenre). */
    fun getAlbumsByGenre(genre: String?, size: Int): MutableLiveData<List<AlbumID3>> {
        val albums = MutableLiveData<List<AlbumID3>>()
        listClient.getAlbumList2ByGenre(genre, size, 0).enqueueSubsonic(onFailure = { albums.value = emptyList() }) { response ->
            albums.value = response?.albumList2?.albums.orEmpty()
        }
        return albums
    }

    fun getAlbums(type: String?, size: Int, fromYear: Int?, toYear: Int?): MutableLiveData<List<AlbumID3>> {
        val listLiveAlbums = MutableLiveData<List<AlbumID3>>(emptyList())
        listClient.getAlbumList2(type, size, 0, fromYear, toYear).enqueueSubsonic(onFailure = {
            Log.e(TAG, "Fallo de red en getAlbums")
            listLiveAlbums.value = emptyList()
        }) { response ->
            val albums = response?.albumList2?.albums
            if (albums == null) Log.e(TAG, "Respuesta sin álbumes en getAlbums")
            listLiveAlbums.value = albums.orEmpty()
        }
        return listLiveAlbums
    }

    /** Respuesta única: la lista, o null si la petición falla. */
    fun interface AlbumListCallback {
        fun onResult(albums: List<@JvmSuppressWildcards AlbumID3>?)
    }

    /**
     * Como getAlbums, pero sin valor inicial vacío: avisa una sola vez y distingue "sin álbumes"
     * (lista vacía) de "falló" (null). Lo usa el inicio para no mostrar secciones vacías.
     */
    fun fetchAlbumList(type: String?, size: Int, callback: AlbumListCallback) {
        listClient.getAlbumList2(type, size, 0, null, null).enqueueSubsonic(onFailure = { callback.onResult(null) }) { response ->
            val list = response?.albumList2
            callback.onResult(if (list != null) list.albums.orEmpty() else null)
        }
    }

    fun getStarredAlbums(random: Boolean, size: Int): MutableLiveData<List<AlbumID3>> {
        val starredAlbums = MutableLiveData<List<AlbumID3>>(emptyList())
        listClient.getStarred2().enqueueSubsonic { response ->
            val albums = response?.starred2?.albums
            if (albums != null) starredAlbums.value = pick(albums, random, size)
        }
        return starredAlbums
    }

    fun setRating(id: String?, rating: Int) {
        App.getSubsonicClientInstance(false).mediaAnnotationClient.setRating(id, rating).enqueueSubsonic {}
    }

    fun getAlbumTracks(id: String?): MutableLiveData<List<Child>> {
        val albumTracks = MutableLiveData<List<Child>>()
        getAlbumTracks(id) { albumTracks.value = it }
        return albumTracks
    }

    /** Callback-based album fetch that always reports (empty list on failure). */
    fun getAlbumTracks(id: String?, onResult: Consumer<List<@JvmSuppressWildcards Child>>) {
        browsingClient.getAlbum(id).enqueueSubsonic(onFailure = { onResult.accept(emptyList()) }) { response ->
            onResult.accept(response?.album?.songs.orEmpty())
        }
    }

    fun getAlbum(id: String?): MutableLiveData<AlbumID3> {
        val album = MutableLiveData<AlbumID3>()
        browsingClient.getAlbum(id).enqueueSubsonic { response ->
            val value = response?.album
            if (value != null) album.value = value
        }
        return album
    }

    fun getAlbumInfo(id: String?): MutableLiveData<AlbumInfo> {
        val albumInfo = MutableLiveData<AlbumInfo>()
        browsingClient.getAlbumInfo2(id).enqueueSubsonic { response ->
            val value = response?.albumInfo
            if (value != null) albumInfo.value = value
        }
        return albumInfo
    }

    private companion object {
        const val TAG = "AlbumRepository"
    }
}
