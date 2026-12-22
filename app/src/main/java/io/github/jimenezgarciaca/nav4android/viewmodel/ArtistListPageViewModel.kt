package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.util.Constants

class ArtistListPageViewModel(application: Application) : AndroidViewModel(application) {
    private val artistRepository = ArtistRepository()
    var title: String? = null

    /** Solo existe la variante de favoritos (la de descargados no tenía datos y se quitó en R3). */
    fun getArtistList(): LiveData<List<ArtistID3>> =
        if (title == Constants.ARTIST_STARRED) artistRepository.getStarredArtists(false, -1)
        else MutableLiveData(emptyList())
}
