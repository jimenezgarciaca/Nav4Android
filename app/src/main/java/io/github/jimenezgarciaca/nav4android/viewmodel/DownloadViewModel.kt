package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.asFlow
import androidx.lifecycle.viewModelScope
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.download.DownloadEntry
import io.github.jimenezgarciaca.nav4android.ui.download.DownloadGroup
import io.github.jimenezgarciaca.nav4android.ui.download.DownloadGrouping
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioReader
import io.github.jimenezgarciaca.nav4android.util.Preferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lo que muestra Descargas: el nivel superior agrupado o un grupo abierto. */
data class DownloadState(
    val loaded: Boolean = false,
    val group: DownloadGroup = DownloadGroup.TRACKS,
    /** Pila de grupos abiertos (artista → álbum). Vacía en el nivel superior. */
    val path: List<DownloadEntry> = emptyList(),
    val entries: List<DownloadEntry> = emptyList(),
    val tracks: List<Child> = emptyList(),
    val durationSeconds: Long = 0,
    val bytes: Long = 0,
    val total: Int = 0,
)

/**
 * Descargas (R3, propuesta A). Las agrupaciones se calculan fuera del hilo principal cada vez que
 * cambia la tabla de descargas o el agrupamiento.
 */
class DownloadViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = DownloadRepository()

    private val _state = MutableStateFlow(DownloadState(group = DownloadGroup.fromPreference(Preferences.getDefaultDownloadViewType())))
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    /** -1 sin carpeta; 0 sin cambios; n descargas quitadas. */
    private val _refreshResult = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val refreshResult: SharedFlow<Int> = _refreshResult

    private var all: List<Child> = emptyList()
    private var playlistCovers: Map<String, String> = emptyMap()

    init {
        viewModelScope.launch {
            repository.getLiveDownload().asFlow().collect { downloads ->
                all = downloads
                playlistCovers = withContext(Dispatchers.IO) { loadPlaylistCovers(downloads) }
                rebuild()
            }
        }
    }

    fun setGroup(group: DownloadGroup) {
        Preferences.setDefaultDownloadViewType(group.preference)
        _state.value = _state.value.copy(group = group, path = emptyList())
        viewModelScope.launch { rebuild() }
    }

    fun open(entry: DownloadEntry) {
        _state.value = _state.value.copy(path = _state.value.path + entry)
        viewModelScope.launch { rebuild() }
    }

    /** true si había un grupo abierto que cerrar. */
    fun back(): Boolean {
        val path = _state.value.path
        if (path.isEmpty()) return false
        _state.value = _state.value.copy(path = path.dropLast(1))
        viewModelScope.launch { rebuild() }
        return true
    }

    /** Las canciones del nivel que se ve, para reproducir o barajar. */
    fun currentSongs(): List<Child> = _state.value.path.lastOrNull()?.songs ?: DownloadGrouping.tracks(all)

    private suspend fun rebuild() {
        val snapshot = _state.value
        val songs = all
        val covers = playlistCovers
        val built = withContext(Dispatchers.Default) {
            // Los grupos abiertos se recalculan con los datos nuevos: si un álbum ya no tiene descargas, se cierra.
            val path = snapshot.path.mapNotNull { open -> refreshEntry(open, songs, covers) }
            val scope = path.lastOrNull()?.songs ?: songs
            val last = path.lastOrNull()
            val tracks = DownloadGrouping.tracks(scope)
            val entries = when {
                last == null -> DownloadGrouping.group(songs, snapshot.group, covers)
                last.kind == DownloadGroup.ARTISTS -> DownloadGrouping.group(last.songs, DownloadGroup.ALBUMS, covers)
                else -> emptyList()
            }
            val (duration, bytes) = DownloadGrouping.totals(tracks)
            snapshot.copy(loaded = true, path = path, entries = entries, tracks = tracks,
                durationSeconds = duration, bytes = bytes, total = DownloadGrouping.tracks(songs).size)
        }
        // Si mientras tanto cambió el agrupamiento o se abrió otro grupo, manda lo último.
        val now = _state.value
        if (now.group == snapshot.group && now.path.map { it.key } == snapshot.path.map { it.key }) _state.value = built
    }

    private fun refreshEntry(open: DownloadEntry, songs: List<Child>, covers: Map<String, String>): DownloadEntry? {
        val kind = if (open.kind == DownloadGroup.TRACKS) return open else open.kind
        val source = DownloadGrouping.group(songs, kind, covers)
        return source.firstOrNull { it.key == open.key }
    }

    private fun loadPlaylistCovers(downloads: List<Download>): Map<String, String> {
        val ids = downloads.mapNotNull { it.playlistId }.distinct()
        if (ids.isEmpty()) return emptyMap()
        val dao = AppDatabase.getInstance().playlistDao()
        return ids.mapNotNull { id -> runCatching { dao.getPlaylistCoverArtId(id) }.getOrNull()?.let { id to it } }.toMap()
    }

    fun refreshExternalDownloads() {
        viewModelScope.launch(Dispatchers.IO) {
            if (Preferences.getDownloadDirectoryUri() == null) {
                _refreshResult.tryEmit(-1)
                return@launch
            }
            val downloads = repository.getAllDownloads()
            val missing = downloads.filter { download ->
                val uri = download.downloadUri?.takeIf { it.isNotEmpty() }?.let(Uri::parse) ?: return@filter false
                if (!uri.scheme.equals("content", ignoreCase = true)) return@filter false
                val file = try {
                    DocumentFile.fromSingleUri(getApplication(), uri)
                } catch (e: SecurityException) {
                    null
                }
                file == null || !file.exists()
            }
            if (missing.isNotEmpty()) {
                missing.forEach { ExternalAudioReader.removeMetadata(it) }
                repository.delete(missing.map { it.id })
                ExternalAudioReader.refreshCache()
            }
            _refreshResult.tryEmit(missing.size)
        }
    }
}
