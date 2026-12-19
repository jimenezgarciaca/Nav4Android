package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import io.github.jimenezgarciaca.nav4android.repository.AlbumRepository
import io.github.jimenezgarciaca.nav4android.repository.OfflineFavoriteSync
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.util.Preferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Datos del inicio: accesos rápidos (escuchados hace poco), añadidos recientemente y más
 * escuchados. Tres peticiones getAlbumList2; «Descubre álbumes» salió en R3.
 *
 * Cada lista empieza en null («cargando») y recibe una respuesta por carga: la lista nueva o, si la
 * petición falla, lo que había (vacía si no había nada). Así la pantalla no pinta secciones vacías.
 */
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val albumRepository = AlbumRepository()

    private val _recent = MutableStateFlow<List<AlbumID3>?>(null)
    private val _newest = MutableStateFlow<List<AlbumID3>?>(null)
    private val _frequent = MutableStateFlow<List<AlbumID3>?>(null)
    private val _refreshing = MutableStateFlow(false)

    val recentAlbums: StateFlow<List<AlbumID3>?> = _recent.asStateFlow()
    val newestAlbums: StateFlow<List<AlbumID3>?> = _newest.asStateFlow()
    val frequentAlbums: StateFlow<List<AlbumID3>?> = _frequent.asStateFlow()
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private var loaded = false
    private var loadedMusicFolderId: String? = null

    // Las respuestas de una carga anterior (otra biblioteca, o antes de refrescar) se descartan.
    private var generation = 0
    private var pending = 0

    init {
        OfflineFavoriteSync.start(application)
    }

    /** Carga si no se ha cargado aún o si ha cambiado la biblioteca activa. */
    fun loadIfNeeded() {
        if (loaded && loadedMusicFolderId == Preferences.getActiveMusicFolderId()) return
        if (loaded) {
            // Otra biblioteca: lo de la anterior no debe seguir en pantalla si una petición falla.
            _recent.value = null
            _newest.value = null
            _frequent.value = null
        }
        refresh()
    }

    fun refresh() {
        loaded = true
        loadedMusicFolderId = Preferences.getActiveMusicFolderId()
        val current = ++generation
        pending = 3
        _refreshing.value = true
        fetch("recent", QUICK_ACCESS_ALBUMS, _recent, current)
        fetch("newest", SECTION_SIZE, _newest, current)
        fetch("frequent", SECTION_SIZE, _frequent, current)
    }

    private fun fetch(type: String, size: Int, target: MutableStateFlow<List<AlbumID3>?>, requestGeneration: Int) {
        albumRepository.fetchAlbumList(type, size) { albums ->
            if (requestGeneration != generation) return@fetchAlbumList
            // Siempre se emite algo, también si falla (lo que había, o vacío): así la pantalla sabe
            // que la carga terminó y puede parar el indicador de refresco.
            target.value = albums ?: target.value ?: emptyList()
            if (--pending == 0) _refreshing.value = false
        }
    }

    companion object {
        const val QUICK_ACCESS_ALBUMS = 7
        const val SECTION_SIZE = 20
    }
}
