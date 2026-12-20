package io.github.jimenezgarciaca.nav4android.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.jimenezgarciaca.nav4android.model.RecentSearch
import io.github.jimenezgarciaca.nav4android.repository.SearchingRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.search.BestMatch
import io.github.jimenezgarciaca.nav4android.ui.search.BestMatchPicker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class SearchFilter { ALL, ARTISTS, ALBUMS, SONGS }

data class SearchResults(
    val query: String,
    val best: BestMatch?,
    val artists: List<ArtistID3>,
    val albums: List<AlbumID3>,
    val songs: List<Child>,
    val failed: Boolean = false,
) {
    val isEmpty get() = artists.isEmpty() && albums.isEmpty() && songs.isEmpty()
}

/**
 * Búsqueda (R3, propuesta A): resultados mientras se escribe, con una pausa para no lanzar una
 * consulta por letra. Las búsquedas recientes se guardan al confirmar o al tocar un resultado.
 */
class SearchViewModel : ViewModel() {
    private val repository = SearchingRepository()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _filter = MutableStateFlow(SearchFilter.ALL)
    val filter: StateFlow<SearchFilter> = _filter.asStateFlow()

    private val _results = MutableStateFlow<SearchResults?>(null)
    val results: StateFlow<SearchResults?> = _results.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _recent = MutableStateFlow<List<String>>(emptyList())
    val recent: StateFlow<List<String>> = _recent.asStateFlow()

    private var pending: Job? = null
    private var generation = 0

    init {
        loadRecent()
    }

    fun onQueryChange(text: String) {
        _query.value = text
        pending?.cancel()
        val q = text.trim()
        if (q.length < MIN_LENGTH) {
            generation++
            _results.value = null
            _loading.value = false
            _filter.value = SearchFilter.ALL
            return
        }
        pending = viewModelScope.launch {
            delay(DEBOUNCE_MS)
            run(q)
        }
    }

    /** Confirmar con el teclado o tocar una búsqueda reciente. */
    fun submit(text: String = _query.value) {
        val q = text.trim()
        if (q.length < MIN_LENGTH) return
        pending?.cancel()
        _query.value = text
        remember(q)
        if (_results.value?.query != q) run(q)
    }

    fun setFilter(filter: SearchFilter) {
        _filter.value = filter
    }

    /** Se llama al abrir o reproducir un resultado: la búsqueda pasa a recientes. */
    fun rememberCurrent() {
        val q = _query.value.trim()
        if (q.length >= MIN_LENGTH) remember(q)
    }

    fun deleteRecent(search: String) {
        _recent.value = _recent.value - search
        repository.delete(RecentSearch(search, 0))
    }

    private fun remember(q: String) {
        _recent.value = (listOf(q) + _recent.value.filterNot { it.equals(q, ignoreCase = true) }).take(MAX_RECENT)
        repository.insert(RecentSearch(q, System.currentTimeMillis() / 1000L))
    }

    private fun run(q: String) {
        val gen = ++generation
        _loading.value = true
        repository.search(q) { result ->
            if (gen != generation) return@search
            _loading.value = false
            _results.value = if (result == null) {
                SearchResults(q, null, emptyList(), emptyList(), emptyList(), failed = true)
            } else {
                val artists = result.artists.orEmpty()
                val albums = result.albums.orEmpty()
                SearchResults(q, BestMatchPicker.pick(q, artists, albums), artists, albums, result.songs.orEmpty())
            }
        }
    }

    private fun loadRecent() {
        repository.loadRecent { list ->
            viewModelScope.launch { _recent.value = list.take(MAX_RECENT) }
        }
    }

    companion object {
        const val MIN_LENGTH = 2
        const val DEBOUNCE_MS = 350L
        const val MAX_RECENT = 10
        const val SONGS_IN_ALL = 4
    }
}
