package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.repository.AlbumRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Genre
import io.github.jimenezgarciaca.nav4android.util.Constants
import java.util.Calendar

class AlbumListPageViewModel(application: Application) : AndroidViewModel(application) {
    private val albumRepository = AlbumRepository()
    var title: String? = null
    var artist: ArtistID3? = null
    var albums: List<AlbumID3>? = null
    var maxNumber = 500
    var genre: Genre? = null

    fun getAlbumList(owner: LifecycleOwner): LiveData<List<AlbumID3>> {
        albums?.let { return MutableLiveData(it) }
        val list = MutableLiveData<List<AlbumID3>>(ArrayList())
        fun byType(type: String, from: Int? = null, to: Int? = null, map: (List<AlbumID3>) -> List<AlbumID3> = { it }) =
            albumRepository.getAlbums(type, maxNumber, from, to).observe(owner) { result -> list.postValue(map(result.orEmpty())) }
        return when (title) {
            Constants.ALBUM_RECENTLY_PLAYED -> list.also { byType("recent") }
            Constants.ALBUM_MOST_PLAYED -> list.also { byType("frequent") }
            Constants.ALBUM_RECENTLY_ADDED -> list.also { byType("newest") }
            Constants.ALBUM_STARRED -> albumRepository.getStarredAlbums(false, -1)
            Constants.ALBUM_BY_GENRE -> genre?.let { albumRepository.getAlbumsByGenre(it.genre, maxNumber) } ?: list
            Constants.ALBUM_NEW_RELEASES -> list.also {
                val year = Calendar.getInstance().get(Calendar.YEAR)
                byType("byYear", year, year) { result ->
                    result.sortedWith(compareByDescending(nullsFirst()) { it.created }).take(20)
                }
            }
            else -> list
        }
    }
}
