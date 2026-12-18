package io.github.jimenezgarciaca.nav4android.repository

import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child

class SongRepository {
    private val listClient get() = App.getSubsonicClientInstance(false).albumSongListClient

    fun getStarredSongs(random: Boolean, size: Int): MutableLiveData<List<Child>> {
        val starredSongs = MutableLiveData<List<Child>>(emptyList())
        listClient.getStarred2().enqueueSubsonic { response ->
            val songs = response?.starred2?.songs
            if (songs != null) starredSongs.value = pick(songs, random, size)
        }
        return starredSongs
    }

    fun getRandomSample(number: Int, fromYear: Int?, toYear: Int?): MutableLiveData<List<Child>> {
        val randomSongsSample = MutableLiveData<List<Child>>()
        listClient.getRandomSongs(number, fromYear, toYear).enqueueSubsonic { response ->
            randomSongsSample.value = response?.randomSongs?.songs.orEmpty()
        }
        return randomSongsSample
    }

    /** Todas las canciones favoritas, en una sola emisión; lista vacía si no hay o si falla. */
    fun getStarredSongsOrEmpty(): MutableLiveData<List<Child>> {
        val result = MutableLiveData<List<Child>>()
        listClient.getStarred2().enqueueSubsonic(onFailure = { result.value = emptyList() }) { response ->
            result.value = response?.starred2?.songs.orEmpty()
        }
        return result
    }

    /**
     * Muestra aleatoria que emite siempre, también con lista vacía si la petición falla, para que
     * la pantalla pueda salir del estado de carga y ofrecer reintentar. Género opcional.
     */
    fun getRandomSampleOrEmpty(number: Int, genre: String?): MutableLiveData<List<Child>> {
        val result = MutableLiveData<List<Child>>()
        val call = if (genre == null) {
            listClient.getRandomSongs(number, null, null)
        } else {
            listClient.getRandomSongs(number, null, null, genre)
        }
        call.enqueueSubsonic(onFailure = { result.value = emptyList() }) { response ->
            result.value = response?.randomSongs?.songs.orEmpty()
        }
        return result
    }

    fun getRandomSampleWithGenre(number: Int, fromYear: Int?, toYear: Int?, genre: String?): MutableLiveData<List<Child>> {
        val randomSongsSample = MutableLiveData<List<Child>>()
        listClient.getRandomSongs(number, fromYear, toYear, genre).enqueueSubsonic { response ->
            randomSongsSample.value = response?.randomSongs?.songs.orEmpty()
        }
        return randomSongsSample
    }

    fun scrobble(id: String?, submission: Boolean) {
        App.getSubsonicClientInstance(false).mediaAnnotationClient.scrobble(id, submission).enqueueSubsonic {}
    }

    fun setRating(id: String?, rating: Int) {
        App.getSubsonicClientInstance(false).mediaAnnotationClient.setRating(id, rating).enqueueSubsonic {}
    }

    fun getSongsByGenre(id: String?, page: Int): MutableLiveData<List<Child>> {
        val songsByGenre = MutableLiveData<List<Child>>()
        listClient.getSongsByGenre(id, 100, 100 * page).enqueueSubsonic { response ->
            val genre = response?.songsByGenre
            if (genre != null) songsByGenre.value = genre.songs
        }
        return songsByGenre
    }

    fun getSongsByGenres(genresId: List<String>): MutableLiveData<List<Child>> {
        val songsByGenre = MutableLiveData<List<Child>>()
        for (id in genresId) {
            listClient.getSongsByGenre(id, 500, 0).enqueueSubsonic { response ->
                songsByGenre.value = response?.songsByGenre?.songs.orEmpty()
            }
        }
        return songsByGenre
    }

    fun getSong(id: String?): MutableLiveData<Child> {
        val song = MutableLiveData<Child>()
        App.getSubsonicClientInstance(false).browsingClient.getSong(id).enqueueSubsonic { response ->
            if (response != null) song.value = response.song
        }
        return song
    }
}
