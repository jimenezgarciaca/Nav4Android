package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import io.github.jimenezgarciaca.nav4android.repository.GenreRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Genre

class FilterViewModel(application: Application) : AndroidViewModel(application) {
    private val genreRepository = GenreRepository()
    val filters = ArrayList<String>()
    val filterNames = ArrayList<String>()

    val genreList: LiveData<List<Genre>> get() = genreRepository.getGenres(false, -1)

    fun addFilter(filterId: String, filterName: String) {
        filters.add(filterId)
        filterNames.add(filterName)
    }

    fun removeFilter(filterId: String, filterName: String) {
        filters.remove(filterId)
        filterNames.remove(filterName)
    }
}
