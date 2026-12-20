package io.github.jimenezgarciaca.nav4android.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.asFlow
import androidx.lifecycle.viewModelScope
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.repository.GenreRepository
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.repository.enqueueSubsonic
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Genre
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.ui.catalogue.CatalogueSort
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.Preferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Estado común: lo cargado, el filtro de texto, el orden y si sigue cargando. */
abstract class CatalogueViewModel<T>(initialSort: String) : ViewModel() {
    protected val items = MutableStateFlow<List<T>>(emptyList())
    protected val _filter = MutableStateFlow("")
    val filter: StateFlow<String> = _filter.asStateFlow()
    protected val _sort = MutableStateFlow(initialSort)
    val sort: StateFlow<String> = _sort.asStateFlow()
    protected val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    fun setFilter(text: String) {
        _filter.value = text
    }

    open fun setSort(order: String) {
        _sort.value = order
    }

    /** Visita nueva desde la biblioteca: sin filtro. Al volver atrás se conserva. */
    open fun startVisit() {
        _filter.value = ""
    }
}

class AlbumCatalogueViewModel : CatalogueViewModel<AlbumID3>(Preferences.getAlbumSortOrder()) {
    private val random = MutableStateFlow<List<AlbumID3>?>(null)
    private var loadedOnce = false
    private var generation = 0

    val shown: StateFlow<List<AlbumID3>> = combine(items, _sort, _filter, random) { all, sort, query, shuffled ->
        val ordered = if (sort == Constants.ALBUM_ORDER_BY_RANDOM) shuffled ?: all else CatalogueSort.albums(all, sort)
        CatalogueSort.filter(ordered, query) { it.name }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    override fun startVisit() {
        super.startVisit()
        random.value = null
        reshuffle()
        if (!loadedOnce) load()
    }

    override fun setSort(order: String) {
        Preferences.setAlbumSortOrder(order)
        // Elegir de nuevo "Aleatorio" vuelve a barajar.
        if (order == Constants.ALBUM_ORDER_BY_RANDOM) random.value = null
        super.setSort(order)
        reshuffle()
    }

    fun load() {
        loadedOnce = true
        val gen = ++generation
        items.value = emptyList()
        _loading.value = true
        loadPage(gen, 0)
    }

    private fun loadPage(gen: Int, offset: Int) {
        App.getSubsonicClientInstance(false).albumSongListClient
            .getAlbumList2("alphabeticalByName", PAGE, offset, null, null)
            .enqueueSubsonic(onFailure = { if (gen == generation) _loading.value = false }) { response ->
                if (gen != generation) return@enqueueSubsonic
                val page = response?.albumList2?.albums.orEmpty()
                items.value = items.value + page
                reshuffle()
                if (page.size == PAGE) loadPage(gen, offset + PAGE) else _loading.value = false
            }
    }

    private fun reshuffle() {
        if (_sort.value == Constants.ALBUM_ORDER_BY_RANDOM) random.value = CatalogueSort.extendRandom(random.value, items.value)
    }

    override fun onCleared() {
        generation++
        super.onCleared()
    }

    private companion object {
        const val PAGE = 500
    }
}

class ArtistCatalogueViewModel : CatalogueViewModel<ArtistID3>(Preferences.getArtistSortOrder()) {
    private var loadedOnce = false

    val shown: StateFlow<List<ArtistID3>> = combine(items, _sort, _filter) { all, sort, query ->
        CatalogueSort.filter(CatalogueSort.artists(all, sort), query) { it.name }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    override fun startVisit() {
        super.startVisit()
        if (!loadedOnce) load()
    }

    fun load() {
        loadedOnce = true
        _loading.value = true
        App.getSubsonicClientInstance(false).browsingClient.getArtists()
            .enqueueSubsonic(onFailure = { _loading.value = false }) { response ->
                items.value = response?.artists?.indices.orEmpty().flatMap { it.artists.orEmpty() }
                _loading.value = false
            }
    }
}

class GenreCatalogueViewModel : CatalogueViewModel<Genre>(Constants.GENRE_ORDER_BY_NAME) {
    private var loadedOnce = false

    val shown: StateFlow<List<Genre>> = combine(items, _sort, _filter) { all, sort, query ->
        CatalogueSort.filter(CatalogueSort.genres(all, sort), query) { it.genre }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    override fun startVisit() {
        super.startVisit()
        if (!loadedOnce) load()
    }

    fun load() {
        loadedOnce = true
        _loading.value = true
        val live = GenreRepository().getGenres(false, -1)
        live.observeForever(object : androidx.lifecycle.Observer<List<Genre>> {
            override fun onChanged(value: List<Genre>) {
                live.removeObserver(this)
                items.value = value
                _loading.value = false
            }
        })
    }
}

/** Las listas vienen de la base de datos, ordenadas allí; el servidor solo refresca la tabla. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistCatalogueViewModel : CatalogueViewModel<Playlist>(Preferences.getHomeSortPlaylists()) {
    private val repository = PlaylistRepository()
    private var refreshed = false

    val shown: StateFlow<List<Playlist>> = combine(
        _sort.flatMapLatest { repository.getSortedPlaylists(it).asFlow() }, _filter,
    ) { list, query -> CatalogueSort.filter(list.orEmpty(), query) { it.name } }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    override fun setSort(order: String) {
        Preferences.setHomeSortPlaylists(order)
        super.setSort(order)
    }

    override fun startVisit() {
        super.startVisit()
        if (refreshed) return
        refreshed = true
        // Refresca la tabla desde el servidor; la lista llega por la consulta ordenada.
        val live = repository.getPlaylists(false, -1)
        live.observeForever(object : androidx.lifecycle.Observer<List<Playlist>> {
            override fun onChanged(value: List<Playlist>) {
                live.removeObserver(this)
                _loading.value = false
            }
        })
        viewModelScope.launch { kotlinx.coroutines.delay(10_000); _loading.value = false }
    }
}
