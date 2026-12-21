package io.github.jimenezgarciaca.nav4android.ui.dialog

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.LiveData
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences

/**
 * «A una lista» (R3, en Compose): las listas del servidor arriba, un toque añade; abajo, «Crear» y
 * «Cancelar». Sin el interruptor de lista pública: añadir no cambia la visibilidad de la lista.
 */
@UnstableApi
class PlaylistChooserDialog : DialogFragment() {
    private val repository = PlaylistRepository()
    private var playlists: LiveData<List<Playlist>>? = null

    private val songs: ArrayList<Child>
        get() = requireArguments().getParcelableArrayList<Child>(Constants.TRACKS_OBJECT) ?: arrayListOf()

    // Vista propia del fragmento (no setView del diálogo): así Compose encuentra el ciclo de vida.
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { ScreenTheme { Content() } }
        }

    override fun onStart() {
        super.onStart()
        val width = (resources.displayMetrics.widthPixels * 0.9).toInt()
        dialog?.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    @androidx.compose.runtime.Composable
    private fun Content() {
        val live = remember {
            playlists ?: run {
                repository.refreshAllPlaylists()
                repository.getSortedPlaylists(Preferences.getHomeSortPlaylists()).also { playlists = it }
            }
        }
        val list by live.observeAsState()
        Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
            Text(stringResource(R.string.playlist_chooser_dialog_title), style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp))
            Box(Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 400.dp)) {
                when {
                    list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    list.isNullOrEmpty() -> Text(stringResource(R.string.playlist_chooser_dialog_empty),
                        style = MaterialTheme.typography.bodyLarge, modifier = Modifier.align(Alignment.Center).padding(16.dp))
                    else -> LazyColumn(Modifier.fillMaxWidth()) {
                        items(list.orEmpty(), key = { it.id }) { p -> PlaylistRow(p) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = ::dismiss) { Text(stringResource(R.string.playlist_chooser_dialog_cancel_button)) }
                TextButton(onClick = ::createNew) { Text(stringResource(R.string.playlist_chooser_dialog_create_button)) }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun PlaylistRow(p: Playlist) {
        Row(Modifier.fillMaxWidth().clickable { addTo(p) }.padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CoverArt(p.coverArtId, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)), size = 150,
                placeholderRes = R.drawable.ic_placeholder_playlist, iconSize = 20.dp)
            Column(Modifier.weight(1f)) {
                Text(p.name.orEmpty(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.playlist_counted_tracks, p.songCount, MusicUtil.getReadableDurationString(p.duration, false)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }

    private fun createNew() {
        NewPlaylistDialog().apply { arguments = Bundle().apply { putParcelableArrayList(Constants.TRACKS_OBJECT, songs) } }
            .show(requireActivity().supportFragmentManager, null)
        dismiss()
    }

    private fun addTo(p: Playlist) {
        val ids = songs.map { it.id }
        if (ids.isEmpty()) {
            Toast.makeText(requireContext(), R.string.playlist_chooser_dialog_toast_add_failure, Toast.LENGTH_SHORT).show()
            return
        }
        val activity = requireActivity()
        val appContext = activity.applicationContext
        val callback = object : PlaylistRepository.AddToPlaylistCallback {
            override fun onSuccess() = toast(activity, appContext.getString(R.string.playlist_chooser_dialog_toast_add_success, p.name.orEmpty()))
            override fun onFailure() = toast(activity, appContext.getString(R.string.playlist_chooser_dialog_toast_add_failure))
            override fun onAllSkipped() = toast(activity, appContext.getString(R.string.playlist_chooser_dialog_toast_all_skipped))
        }
        dismiss()
        if (Preferences.allowPlaylistDuplicates()) {
            repository.addSongToPlaylist(p.id, ArrayList(ids), null, callback)
            return
        }
        // Sin duplicados: se quitan las que ya están. La actividad observa porque el diálogo ya se ha cerrado.
        val current = repository.getPlaylistSongs(p.id)
        current.observe(activity, object : androidx.lifecycle.Observer<List<Child>?> {
            override fun onChanged(value: List<Child>?) {
                current.removeObserver(this)
                val present = value.orEmpty().mapTo(HashSet()) { it.id }
                repository.addSongToPlaylist(p.id, ArrayList(ids.filter { it !in present }), null, callback)
            }
        })
    }

    private fun toast(activity: android.app.Activity, text: String) =
        activity.runOnUiThread { Toast.makeText(activity.applicationContext, text, Toast.LENGTH_SHORT).show() }
}
