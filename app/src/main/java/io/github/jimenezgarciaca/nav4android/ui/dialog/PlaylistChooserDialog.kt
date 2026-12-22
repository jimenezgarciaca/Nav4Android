package io.github.jimenezgarciaca.nav4android.ui.dialog

import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.ui.nav.Overlay
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.Preferences

/**
 * «A una lista»: las listas del servidor; un toque añade y cierra. «Crear» abre la lista nueva.
 * En Compose dentro de la actividad (R4d); el cierre de la build 198 venía de meter Compose en un
 * DialogFragment, que ya no se usa.
 */
@UnstableApi
class PlaylistChooserDialog : Overlay() {
    private val repository = PlaylistRepository()
    private lateinit var live: LiveData<List<Playlist>>

    private val songs: ArrayList<Child>
        get() = arguments?.getParcelableArrayList<Child>(Constants.TRACKS_OBJECT) ?: arrayListOf()

    override fun onCreate(): Boolean {
        repository.refreshAllPlaylists()
        live = repository.getSortedPlaylists(Preferences.getHomeSortPlaylists())
        return true
    }

    @Composable
    override fun Content() {
        val playlists by live.observeAsState()
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(stringResource(R.string.playlist_chooser_dialog_title)) },
            text = {
                val list = playlists.orEmpty()
                if (playlists != null && list.isEmpty()) {
                    Text(stringResource(R.string.playlist_chooser_dialog_empty))
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(list, key = { it.id }) { p ->
                            Text(p.name.orEmpty(), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().clickable { dismiss(); addTo(p) }.padding(vertical = 14.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = ::dismiss) { Text(stringResource(R.string.playlist_chooser_dialog_cancel_button)) }
            },
            dismissButton = {
                TextButton(onClick = { dismiss(); createNew() }) { Text(stringResource(R.string.playlist_chooser_dialog_create_button)) }
            },
        )
    }

    private fun createNew() {
        NewPlaylistDialog().apply { arguments = Bundle().apply { putParcelableArrayList(Constants.TRACKS_OBJECT, songs) } }.show(main)
    }

    private fun addTo(p: Playlist) {
        val activity = main
        val appContext = activity.applicationContext
        val ids = songs.map { it.id }
        if (ids.isEmpty()) {
            Toast.makeText(appContext, R.string.playlist_chooser_dialog_toast_add_failure, Toast.LENGTH_SHORT).show()
            return
        }
        fun toast(text: String) = activity.runOnUiThread { Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show() }
        val callback = object : PlaylistRepository.AddToPlaylistCallback {
            override fun onSuccess() = toast(appContext.getString(R.string.playlist_chooser_dialog_toast_add_success, p.name.orEmpty()))
            override fun onFailure() = toast(appContext.getString(R.string.playlist_chooser_dialog_toast_add_failure))
            override fun onAllSkipped() = toast(appContext.getString(R.string.playlist_chooser_dialog_toast_all_skipped))
        }
        if (Preferences.allowPlaylistDuplicates()) {
            repository.addSongToPlaylist(p.id, ArrayList(ids), null, callback)
            return
        }
        // Sin duplicados: se quitan las que ya están. Observa la actividad: el diálogo ya está cerrado.
        val current = repository.getPlaylistSongs(p.id)
        current.observe(activity, object : Observer<List<Child>?> {
            override fun onChanged(value: List<Child>?) {
                current.removeObserver(this)
                val present = value.orEmpty().mapTo(HashSet()) { it.id }
                repository.addSongToPlaylist(p.id, ArrayList(ids.filter { it !in present }), null, callback)
            }
        })
    }
}
