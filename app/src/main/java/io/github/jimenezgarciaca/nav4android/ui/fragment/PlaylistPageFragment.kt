package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.ui.components.SongRow
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaylistEditorDialog
import io.github.jimenezgarciaca.nav4android.ui.page.PageMenuItem
import io.github.jimenezgarciaca.nav4android.ui.page.PageScaffold
import io.github.jimenezgarciaca.nav4android.ui.page.PlaylistHeader
import io.github.jimenezgarciaca.nav4android.ui.page.PlaylistHeaderActions
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaybackViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaylistPageViewModel

/** Página de lista entera en Compose (R3). Mantiene la sincronización de descargas de la lista. */
@UnstableApi
class PlaylistPageFragment : ComposePageFragment(), PlaylistHeaderActions {
    private lateinit var viewModel: PlaylistPageViewModel
    private lateinit var playback: PlaybackViewModel
    private var playlist by mutableStateOf<Playlist?>(null)
    private var missingDialog: AlertDialog? = null
    private var keptSynced = false
    private var keptStateKnown = false
    private var lastSyncedIds: List<String>? = null
    private var downloadAllWaiting = false
    private var freshOpen = true

    override fun setup(args: Bundle): Boolean {
        val arg = args.getParcelable<Playlist>(Constants.PLAYLIST_OBJECT) ?: return false
        viewModel = ViewModelProvider(requireActivity())[PlaylistPageViewModel::class.java]
        playback = ViewModelProvider(requireActivity())[PlaybackViewModel::class.java]
        viewModel.setPlaylist(arg)
        viewModel.updateLastPlayed(arg.id)
        playlist = arg
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        freshOpen = savedInstanceState == null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (playlist == null) return
        viewModel.playlistMissingEvent.observe(viewLifecycleOwner) { missing ->
            if (missing != true || missingDialog?.isShowing == true) return@observe
            missingDialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.playlist_error_not_found_title)
                .setMessage(R.string.playlist_error_not_found_message)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    viewModel.clearPlaylistMissingEvent()
                    context?.let { Toast.makeText(it, R.string.playlist_error_not_found_toast, Toast.LENGTH_SHORT).show() }
                    back()
                }
                .setCancelable(false)
                .show()
        }
        // Con "Mantener sincronizada", al abrir se vuelve a pedir la lista y se bajan las que falten.
        viewModel.isKeptSynced().observe(viewLifecycleOwner) { kept ->
            keptSynced = kept == true
            if (freshOpen && !keptStateKnown && keptSynced && viewModel.songs().value != null) viewModel.refreshSongs()
            keptStateKnown = true
        }
        viewModel.playlistSongLiveList.observe(viewLifecycleOwner) { songs -> if (songs != null && keptSynced) syncIfChanged(songs) }
        activity.supportFragmentManager.setFragmentResultListener(PlaylistEditorDialog.RESULT_RENAMED, viewLifecycleOwner) { _, result ->
            val current = viewModel.playlist ?: return@setFragmentResultListener
            val name = result.getString(PlaylistEditorDialog.RESULT_NAME) ?: return@setFragmentResultListener
            if (current.id != result.getString(PlaylistEditorDialog.RESULT_PLAYLIST_ID)) return@setFragmentResultListener
            current.name = name
            // Copia para que Compose vuelva a pintar la cabecera.
            playlist = null
            playlist = current
        }
    }

    override fun onStart() {
        super.onStart()
        MediaManager.registerPlaybackObserver(browserFuture, playback)
    }

    override fun onDestroyView() {
        missingDialog?.takeIf { it.isShowing }?.dismiss()
        missingDialog = null
        downloadAllWaiting = false
        lastSyncedIds = null
        super.onDestroyView()
    }

    @Composable
    override fun Screen() {
        val p = playlist ?: return
        val songs by viewModel.playlistSongLiveList.observeAsState()
        val downloads by remember { DownloadRepository().getLiveDownload() }.observeAsState()
        val playingId by playback.currentSongId.observeAsState()
        val pinned by remember { viewModel.isPinned(viewLifecycleOwner) }.observeAsState(false)
        val kept by viewModel.isKeptSynced().observeAsState(false)
        val tracks = songs.orEmpty()
        val done = remember(downloads) { downloads.orEmpty().filter { it.downloadState == 1 }.mapTo(HashSet()) { it.id } }
        PageScaffold(p.name.orEmpty(), ::back, listOf(
            PageMenuItem(R.string.sheet_quick_queue) { enqueue() },
            PageMenuItem(R.string.menu_keep_synced_button, checked = kept) { toggleKeepSynced(!kept) },
            if (pinned) PageMenuItem(R.string.menu_unpin_button) { viewModel.setPinned(false) }
            else PageMenuItem(R.string.menu_pin_button) { viewModel.setPinned(true) },
            PageMenuItem(R.string.menu_edit_playlist_button, onClick = ::editSongs),
            PageMenuItem(R.string.menu_edit_playlist_details_button, onClick = ::editDetails),
        )) {
            item("header") { PlaylistHeader(p, songs, downloads, this@PlaylistPageFragment) }
            if (songs != null && tracks.isEmpty()) {
                item("empty") {
                    Text(stringResource(R.string.playlist_page_empty), style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp))
                }
            }
            itemsIndexed(tracks, key = { i, s -> "${s.id}-$i" }) { i, song ->
                SongRow(song, song.id == playingId,
                    onClick = { start(MusicUtil.limitPlayableMedia(tracks, i), MusicUtil.getPlayableMediaPosition(tracks, i), p.name) },
                    onOptions = { songOptions(song, i) },
                    downloaded = song.id in done)
            }
        }
    }

    private fun songOptions(song: Child, index: Int) {
        val p = viewModel.playlist ?: return
        activity.navController.navigate(R.id.songBottomSheetDialog, Bundle().apply {
            putParcelable(Constants.TRACK_OBJECT, song)
            // Mientras se guarda un cambio de la lista no se ofrece quitar (la posición podría no valer).
            putInt(Constants.ITEM_POSITION, if (viewModel.isWriting) -1 else index)
            putString(Constants.PLAYLIST_ID, p.id)
            putString(Constants.PLAYLIST_NAME, p.name)
        })
    }

    private fun songs(): List<Child> = viewModel.playlistSongLiveList.value.orEmpty()

    override fun onPlay() = start(songs(), 0, viewModel.playlist?.name)
    override fun onShuffle() = start(songs().shuffled(), 0, viewModel.playlist?.name)
    override fun onDownload() = downloadAll()

    private fun enqueue() {
        val list = songs()
        if (list.isEmpty()) return
        MediaManager.enqueue(browserFuture, list, false)
    }

    private fun toggleKeepSynced(on: Boolean) {
        if (!viewModel.setKeptSynced(on)) return
        keptSynced = on
        if (on) downloadMissing(viewModel.songs().value)
    }

    private fun editSongs() {
        activity.navController.navigate(R.id.playlistEditorFragment, Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, viewModel.playlist) })
    }

    private fun editDetails() {
        PlaylistEditorDialog().apply { arguments = Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, viewModel.playlist) } }
            .show(activity.supportFragmentManager, null)
    }

    private fun syncIfChanged(songs: List<Child>) {
        val ids = songs.map { it.id }
        if (ids == lastSyncedIds) return
        lastSyncedIds = ids
        downloadMissing(songs)
    }

    private fun downloadMissing(songs: List<Child>?) {
        if (songs == null || view == null) return
        val p = viewModel.playlist ?: return
        lastSyncedIds = songs.map { it.id }
        DownloadUtil.downloadMissing(requireContext(), songs, p.id, p.name) { missing ->
            val context = context ?: return@downloadMissing
            if (missing > 0) Toast.makeText(context, resources.getQuantityString(R.plurals.playlist_sync_downloading, missing, missing), Toast.LENGTH_SHORT).show()
        }
    }

    // Se esperan las canciones completas de la lista (no la versión filtrada) antes de descargar.
    private fun downloadAll() {
        if (downloadAllWaiting) return
        downloadAllWaiting = true
        val live = viewModel.songs()
        live.observe(viewLifecycleOwner, object : androidx.lifecycle.Observer<List<Child>?> {
            override fun onChanged(value: List<Child>?) {
                if (value == null) return
                live.removeObserver(this)
                downloadAllWaiting = false
                downloadMissing(value)
            }
        })
    }
}
