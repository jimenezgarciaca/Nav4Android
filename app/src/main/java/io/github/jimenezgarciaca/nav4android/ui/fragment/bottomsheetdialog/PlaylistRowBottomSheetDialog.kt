package io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.media3.common.util.UnstableApi
import androidx.navigation.fragment.NavHostFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaylistEditorDialog
import io.github.jimenezgarciaca.nav4android.ui.sheet.OptionsSheetDialog
import io.github.jimenezgarciaca.nav4android.ui.sheet.SheetAction
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioWriter
import io.github.jimenezgarciaca.nav4android.util.LiveDataUtils
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences

/** Hoja de una fila de lista (biblioteca, catálogo) (R3). Las canciones se piden al tocar. */
@UnstableApi
class PlaylistRowBottomSheetDialog : OptionsSheetDialog() {
    private val repository = PlaylistRepository()
    private lateinit var playlist: Playlist
    private var pinned = false
    private var deleteDialog: AlertDialog? = null

    override fun setup(args: Bundle): Boolean {
        playlist = args.getParcelable(Constants.PLAYLIST_OBJECT) ?: return false
        state.title = playlist.name.orEmpty()
        state.subtitle = getString(R.string.playlist_counted_tracks, playlist.songCount, MusicUtil.getReadableDurationString(playlist.duration, false))
        state.coverArtId = playlist.coverArtId
        state.placeholder = R.drawable.ic_placeholder_playlist
        state.quick = listOf(
            SheetAction(R.drawable.ic_skip_next, R.string.sheet_quick_next) { withSongs { a, s -> MediaManager.enqueue(a.mediaBrowserListenableFuture, s, true); a.setBottomSheetInPeek(true) } },
            SheetAction(R.drawable.ic_queue, R.string.sheet_quick_queue) { withSongs { a, s ->
                MediaManager.enqueue(a.mediaBrowserListenableFuture, s, false)
                Toast.makeText(a, R.string.playlist_added_to_queue, Toast.LENGTH_SHORT).show()
            } },
            SheetAction(R.drawable.ic_shuffle, R.string.menu_play_shuffle_button) { withSongs { a, s ->
                MediaManager.startQueue(a.mediaBrowserListenableFuture, s.shuffled(), 0, playlist.name)
                a.setBottomSheetInPeek(true)
            } },
        )
        buildRows()
        return true
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (!::playlist.isInitialized) return
        repository.getPinnedPlaylists().observe(viewLifecycleOwner) { list ->
            pinned = list.any { it.playlistId == playlist.id }
            buildRows()
        }
    }

    private fun buildRows() {
        state.rows = listOf(
            SheetAction(R.drawable.ic_download, R.string.menu_download_all_button) { withSongs(::downloadAll) },
            SheetAction(R.drawable.ic_sort_list, R.string.menu_edit_playlist_button, ::editSongs),
            SheetAction(R.drawable.ic_edit, R.string.menu_edit_playlist_details_button, ::editDetails),
            if (pinned) SheetAction(R.drawable.ic_push_pin, R.string.menu_unpin_button) { setPinned(false) }
            else SheetAction(R.drawable.ic_push_pin, R.string.menu_pin_button) { setPinned(true) },
            SheetAction(R.drawable.ic_delete, R.string.playlist_editor_dialog_neutral_button, ::confirmDelete),
        )
    }

    private fun bundle() = Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, playlist) }

    // La hoja ya está cerrada al llegar las canciones: se observan en la pantalla de debajo, y si se
    // navega fuera, la acción se descarta.
    private fun withSongs(action: (MainActivity, List<Child>) -> Unit) {
        val activity = activity as? MainActivity ?: return
        val screen = parentFragmentManager.primaryNavigationFragment ?: return
        if (screen.view == null) return
        LiveDataUtils.observePlaylistSongsOnce(screen.viewLifecycleOwner, playlist.id) { songs -> action(activity, songs) }
    }

    private fun downloadAll(activity: MainActivity, songs: List<Child>) {
        if (Preferences.getDownloadDirectoryUri() == null) {
            DownloadUtil.getDownloadTracker(activity).download(MappingUtil.mapDownloads(songs), songs.map { child ->
                Download(child).apply { playlistId = playlist.id; playlistName = playlist.name }
            })
        } else {
            songs.forEach { ExternalAudioWriter.downloadToUserDirectory(activity, it, playlist.id, playlist.name) }
        }
    }

    private fun editSongs() {
        NavHostFragment.findNavController(this).navigate(R.id.playlistEditorFragment, bundle())
    }

    private fun editDetails() {
        PlaylistEditorDialog().apply { arguments = bundle() }.show(main.supportFragmentManager, null)
    }

    private fun setPinned(pin: Boolean) {
        repository.insertIfAbsent(playlist)
        if (pin) repository.pin(playlist.id) else repository.unpin(playlist.id)
    }

    // La confirmación vive en la actividad: la hoja ya se ha cerrado.
    private fun confirmDelete() {
        val activity = main
        val appContext = activity.applicationContext
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.playlist_editor_dialog_neutral_button)
            .setMessage(playlist.name)
            .setPositiveButton(R.string.playlist_editor_dialog_neutral_button) { _, _ ->
                repository.deletePlaylist(playlist.id, object : PlaylistRepository.PlaylistActionCallback {
                    override fun onSuccess() = Toast.makeText(appContext, R.string.playlist_editor_dialog_action_delete_success, Toast.LENGTH_SHORT).show()
                    override fun onFailure() = Toast.makeText(appContext, R.string.playlist_editor_dialog_action_delete_failure, Toast.LENGTH_SHORT).show()
                })
            }
            .setNegativeButton(R.string.playlist_editor_dialog_negative_button, null)
            .show()
    }
}
