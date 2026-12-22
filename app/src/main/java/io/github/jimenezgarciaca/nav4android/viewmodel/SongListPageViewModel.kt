package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository
import io.github.jimenezgarciaca.nav4android.repository.SongRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Genre
import io.github.jimenezgarciaca.nav4android.util.Constants

class SongListPageViewModel(application: Application) : AndroidViewModel(application) {
    private val songRepository = SongRepository()
    private val artistRepository = ArtistRepository()
    var title: String? = null
    var toolbarTitle: String? = null
    var genre: Genre? = null
    var artist: ArtistID3? = null
    private var songList = MutableLiveData<List<Child>>(ArrayList())
    var filters = ArrayList<String>()
    var filterNames = ArrayList<String>()
    var year = 0
    var maxNumberByYear = 500
    var maxNumberByGenre = 500

    // Aleatorio: la tanda se conserva al volver a la página; «Otra tanda» la sustituye.
    private var randomSongs: MutableLiveData<List<Child>>? = null
    private var randomLoading = false

    /** Pide otra tanda de canciones aleatorias. */
    fun refreshRandom() {
        val target = randomSongs ?: MutableLiveData<List<Child>>().also { randomSongs = it }
        if (randomLoading) return
        randomLoading = true
        // observeForever y no el ciclo de vida de la vista: si la vista se destruye antes de la
        // respuesta, randomLoading se quedaría a true y no se podría volver a pedir.
        val request = songRepository.getRandomSampleOrEmpty(RANDOM_BATCH, null)
        request.observeForever(object : Observer<List<Child>> {
            override fun onChanged(value: List<Child>) {
                request.removeObserver(this)
                randomLoading = false
                // Fallo o servidor sin canciones: se conserva la tanda anterior, o vacía si no la había.
                target.value = value.takeIf { it.isNotEmpty() } ?: target.value ?: ArrayList()
            }
        })
    }

    fun getSongList(): LiveData<List<Child>> {
        if (title == Constants.MEDIA_RANDOM) {
            val random = randomSongs ?: MutableLiveData<List<Child>>().also { randomSongs = it }
            // Sin tanda (primera vez o tras un fallo): se pide otra.
            if (random.value.isNullOrEmpty()) refreshRandom()
            songList = random
            return random
        }
        songList = when (title) {
            Constants.MEDIA_BY_GENRE -> songRepository.getRandomSampleWithGenre(maxNumberByGenre, 0, 3000, genre?.genre)
            Constants.MEDIA_BY_ARTIST -> artistRepository.getTopSongs(artist?.name, 50)
            Constants.MEDIA_BY_GENRES -> songRepository.getSongsByGenres(filters)
            Constants.MEDIA_BY_YEAR -> songRepository.getRandomSample(maxNumberByYear, year, year + 10)
            Constants.MEDIA_STARRED -> songRepository.getStarredSongs(false, -1)
            else -> MutableLiveData(ArrayList())
        }
        return songList
    }

    fun getSongsByPage(owner: LifecycleOwner) {
        if (title != Constants.MEDIA_BY_GENRE) return
        val songCount = songList.value?.size ?: 0
        if (songCount > 0 && songCount % maxNumberByGenre != 0) return
        val page = songCount / maxNumberByGenre
        songRepository.getSongsByGenre(genre?.genre, page).observe(owner) { children ->
            if (!children.isNullOrEmpty()) songList.value = songList.value.orEmpty() + children
        }
    }

    val filtersTitle: String get() = filterNames.joinToString(", ")

    companion object {
        const val RANDOM_BATCH = 50
    }
}
