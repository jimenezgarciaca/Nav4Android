package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.navigation.fragment.NavHostFragment
import com.google.android.material.snackbar.Snackbar
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaylistEditorViewModel

/**
 * Editor de las pistas de una lista (R3, en Compose): arrastrar por el asa para ordenar, ✕ para
 * quitar (con deshacer) y Guardar envía la lista entera. Salir descarta los cambios.
 * El ViewModel es de esta pantalla: la lista editada sobrevive al giro y se pierde al salir.
 */
@UnstableApi
class PlaylistEditorFragment : Fragment() {
    private lateinit var viewModel: PlaylistEditorViewModel
    private var undoSnackbar: Snackbar? = null
    private var nextKey = 0L
    /** Filas con una clave propia: una lista puede tener la misma pista dos veces. */
    private val rows = mutableStateListOf<Pair<Long, Child>>()
    private var saving by mutableStateOf(false)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        viewModel = ViewModelProvider(this)[PlaylistEditorViewModel::class.java]
        val playlist = arguments?.getParcelable<Playlist>(Constants.PLAYLIST_OBJECT)
        if (playlist == null) {
            NavHostFragment.findNavController(this).navigateUp()
            return View(requireContext())
        }
        // Solo la primera vez; al girar se conserva la lista editada.
        if (viewModel.playlistToEdit == null) {
            viewModel.setSongsToAdd(null)
            viewModel.setPlaylistToEdit(playlist)
        }
        saving = viewModel.isSavePending
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { ScreenTheme { Screen(playlist.name.orEmpty()) } }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (!::viewModel.isInitialized || viewModel.playlistToEdit == null) return
        viewModel.playlistSongLiveList.observe(viewLifecycleOwner) { songs ->
            if (songs == null) {
                // Sin caché: null significa que falló la carga o la lista ya no existe.
                Toast.makeText(requireContext(), R.string.playlist_editor_load_failure, Toast.LENGTH_SHORT).show()
                NavHostFragment.findNavController(this).navigateUp()
                return@observe
            }
            rows.clear()
            songs.forEach { rows.add(nextKey++ to it) }
        }
        // Con el ciclo de la vista: si el resultado llega con la app en segundo plano, se entrega al volver.
        viewModel.saveResult.observe(viewLifecycleOwner) { message ->
            if (message == null) return@observe
            viewModel.clearSaveResult()
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
            viewModel.clearSavePending()
            saving = false
            if (message == R.string.playlist_editor_dialog_action_save_success) NavHostFragment.findNavController(this).navigateUp()
        }
    }

    override fun onDestroyView() {
        undoSnackbar?.dismiss()
        undoSnackbar = null
        super.onDestroyView()
    }

    @androidx.compose.runtime.Composable
    private fun Screen(title: String) {
        val rowHeight = 64.dp
        val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
        var dragging by mutableStateOfRemember<Long?>(null)
        var offset by androidx.compose.runtime.remember { mutableFloatStateOf(0f) }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { NavHostFragment.findNavController(this@PlaylistEditorFragment).navigateUp() }) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.content_description_back))
                }
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(stringResource(R.string.playlist_editor_dialog_title), style = MaterialTheme.typography.titleLarge)
                    Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(onClick = ::save, enabled = !saving, modifier = Modifier.padding(end = 8.dp)) {
                    Text(stringResource(R.string.playlist_editor_dialog_positive_button))
                }
            }
            Text(stringResource(R.string.playlist_editor_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = dimensionResource(R.dimen.global_padding_bottom))) {
                itemsIndexed(rows, key = { _, r -> r.first }) { _, (key, song) ->
                    val moving = dragging == key
                    Surface(
                        color = if (moving) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                        shadowElevation = if (moving) 6.dp else 0.dp,
                        modifier = Modifier.zIndex(if (moving) 1f else 0f).graphicsLayer { translationY = if (moving) offset else 0f },
                    ) {
                        Row(Modifier.fillMaxWidth().height(rowHeight).padding(start = 4.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(painterResource(R.drawable.ic_drag_handle), contentDescription = stringResource(R.string.playlist_editor_drag),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(48.dp).padding(12.dp).pointerInput(key) {
                                    detectDragGestures(
                                        onDragStart = { if (!saving) { dragging = key; offset = 0f } },
                                        onDragEnd = { dragging = null; offset = 0f },
                                        onDragCancel = { dragging = null; offset = 0f },
                                    ) { change, amount ->
                                        if (dragging != key) return@detectDragGestures
                                        change.consume()
                                        offset += amount.y
                                        val from = rows.indexOfFirst { it.first == key }
                                        if (offset > rowPx / 2 && from < rows.lastIndex) { move(from, from + 1); offset -= rowPx }
                                        else if (offset < -rowPx / 2 && from > 0) { move(from, from - 1); offset += rowPx }
                                    }
                                })
                            CoverArt(song.coverArtId, Modifier.size(44.dp).clip(RoundedCornerShape(4.dp)), size = 150,
                                placeholderRes = R.drawable.ic_placeholder_song, iconSize = 18.dp)
                            Column(Modifier.weight(1f)) {
                                Text(song.title.orEmpty(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(song.artist.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { remove(key) }, enabled = !saving) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.playlist_editor_remove))
                            }
                        }
                    }
                }
            }
        }
    }

    // La lista del ViewModel es la que se guarda: cada cambio se hace en las dos.
    private fun move(from: Int, to: Int) {
        val songs = viewModel.playlistSongLiveList.value as? MutableList<Child> ?: return
        songs.add(to, songs.removeAt(from))
        rows.add(to, rows.removeAt(from))
    }

    private fun remove(key: Long) {
        if (viewModel.isSavePending) return
        val position = rows.indexOfFirst { it.first == key }
        if (position < 0) return
        val removed = viewModel.removeFromPlaylistSongLiveList(position)
        rows.removeAt(position)
        val activity = requireActivity() as MainActivity
        val bind = activity.bind ?: return
        var undone = false
        undoSnackbar = Snackbar.make(bind.playerBottomSheet, R.string.playlist_editor_removed_track, Snackbar.LENGTH_LONG)
            .setAnchorView(activity.snackbarAnchor)
            .setAction(R.string.song_bottom_sheet_undo) {
                if (view == null || undone || viewModel.isSavePending) return@setAction
                undone = true
                val at = viewModel.restoreToPlaylistSongLiveList(position, removed)
                if (at >= 0) rows.add(at, nextKey++ to removed)
            }
        undoSnackbar?.show()
    }

    private fun save() {
        undoSnackbar?.dismiss()
        saving = true
        viewModel.saveTracks()
    }
}

@androidx.compose.runtime.Composable
private fun <T> mutableStateOfRemember(initial: T) = androidx.compose.runtime.remember { mutableStateOf(initial) }
