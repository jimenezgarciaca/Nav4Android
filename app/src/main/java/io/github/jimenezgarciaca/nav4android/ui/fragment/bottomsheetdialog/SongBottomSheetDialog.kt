package io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.navigation.fragment.NavHostFragment
import com.google.android.material.snackbar.Snackbar
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.repository.SimilarRadio
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaylistChooserDialog
import io.github.jimenezgarciaca.nav4android.ui.dialog.RatingDialog
import io.github.jimenezgarciaca.nav4android.ui.dialog.TrackInfoDialog
import io.github.jimenezgarciaca.nav4android.ui.sheet.OptionsSheetDialog
import io.github.jimenezgarciaca.nav4android.ui.sheet.SheetAction
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioReader
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioWriter
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaylistPageViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.SongBottomSheetViewModel

/** Hoja de una canción (R3): Siguiente, A la cola y A una lista arriba; radio, ir al álbum o al artista, descarga e información. */
@UnstableApi
class SongBottomSheetDialog : OptionsSheetDialog() {
    private lateinit var song: Child
    private lateinit var viewModel: SongBottomSheetViewModel
    private var playlistId: String? = null
    private var playlistName: String? = null
    private var position = -1

    override fun setup(args: Bundle): Boolean {
        song = args.getParcelable(Constants.TRACK_OBJECT) ?: return false
        playlistId = args.getString(Constants.PLAYLIST_ID)
        playlistName = args.getString(Constants.PLAYLIST_NAME)
        position = args.getInt(Constants.ITEM_POSITION, -1)
        viewModel = ViewModelProvider(requireActivity())[SongBottomSheetViewModel::class.java]
        viewModel.setSong(song)

        state.title = song.title.orEmpty()
        state.subtitle = listOfNotNull(song.artist, song.album).joinToString(" · ")
        state.coverArtId = song.coverArtId
        state.placeholder = R.drawable.ic_placeholder_song
        state.favorite = FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, song.id, song.starred != null)
        state.onFavorite = { viewModel.setFavorite(requireContext()) }
        state.onFavoriteLong = { dismiss(); rate() }
        state.quick = listOf(
            SheetAction(R.drawable.ic_skip_next, R.string.sheet_quick_next) { enqueue(true) },
            SheetAction(R.drawable.ic_queue, R.string.sheet_quick_queue) { enqueue(false) },
            SheetAction(R.drawable.ic_playlist_add, R.string.sheet_quick_playlist, ::addToPlaylist),
        )
        buildRows()
        return true
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (::song.isInitialized) MappingUtil.observeExternalAudioRefresh(viewLifecycleOwner) { buildRows() }
    }

    private fun buildRows() {
        val rows = mutableListOf(SheetAction(R.drawable.ic_radio, R.string.radio_song, ::radio))
        if (song.albumId != null) rows += SheetAction(R.drawable.ic_albums, R.string.song_bottom_sheet_go_to_album, ::goToAlbum)
        if (song.artistId != null) rows += SheetAction(R.drawable.ic_artists, R.string.song_bottom_sheet_go_to_artist, ::goToArtist)
        rows += if (isDownloaded()) SheetAction(R.drawable.ic_delete, R.string.sheet_remove_download, ::removeDownload)
        else SheetAction(R.drawable.ic_download, R.string.song_bottom_sheet_download, ::download)
        if (playlistId != null && position != -1) rows += SheetAction(R.drawable.ic_delete, R.string.song_bottom_sheet_remove_from_playlist, ::removeFromPlaylist)
        rows += SheetAction(R.drawable.ic_info_stream, R.string.player_menu_info, ::info)
        state.rows = rows
    }

    private fun isDownloaded(): Boolean = if (Preferences.getDownloadDirectoryUri() == null) {
        DownloadUtil.getDownloadTracker(requireContext()).isDownloaded(song.id)
    } else {
        ExternalAudioReader.getUri(song) != null
    }

    private fun enqueue(next: Boolean) {
        MediaManager.enqueue(main.mediaBrowserListenableFuture, song, next)
        main.setBottomSheetInPeek(true)
    }

    private fun radio() {
        Toast.makeText(main, R.string.radio_preparing, Toast.LENGTH_SHORT).show()
        MediaManager.startSimilarRadio(main.mediaBrowserListenableFuture,
            SimilarRadio.Seed.of(Constants.SeedType.TRACK, song.id, song.artistId, song.title), song, null)
        main.setBottomSheetInPeek(true)
    }

    private fun addToPlaylist() {
        PlaylistChooserDialog().apply { arguments = Bundle().apply { putParcelableArrayList(Constants.TRACKS_OBJECT, arrayListOf(song)) } }
            .show(main.supportFragmentManager, null)
    }

    private fun rate() {
        RatingDialog().apply { arguments = Bundle().apply { putParcelable(Constants.TRACK_OBJECT, song) } }.show(main.supportFragmentManager, null)
    }

    private fun info() {
        TrackInfoDialog.newInstance(MappingUtil.mapMediaItem(song).mediaMetadata, song).show(main.supportFragmentManager, null)
    }

    private fun download() {
        val context = main
        if (Preferences.getDownloadDirectoryUri() == null) {
            val download = Download(song).apply { playlistId = this@SongBottomSheetDialog.playlistId; playlistName = this@SongBottomSheetDialog.playlistName }
            DownloadUtil.getDownloadTracker(context).download(MappingUtil.mapDownload(song), download)
        } else {
            ExternalAudioWriter.downloadToUserDirectory(context, song, playlistId, playlistName)
        }
    }

    private fun removeDownload() {
        if (Preferences.getDownloadDirectoryUri() == null) {
            DownloadUtil.getDownloadTracker(main).remove(MappingUtil.mapDownload(song), Download(song))
        } else {
            ExternalAudioReader.delete(song)
        }
    }

    private fun goToAlbum() {
        val nav = NavHostFragment.findNavController(this)
        val activity = main
        val live = viewModel.album
        live.observe(activity) { album ->
            live.removeObservers(activity)
            if (album != null) nav.navigate(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album) })
            else Toast.makeText(activity, R.string.song_bottom_sheet_error_retrieving_album, Toast.LENGTH_SHORT).show()
        }
    }

    private fun goToArtist() {
        val nav = NavHostFragment.findNavController(this)
        val activity = main
        val live = viewModel.artist
        live.observe(activity) { artist ->
            live.removeObservers(activity)
            if (artist != null) nav.navigate(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist) })
            else Toast.makeText(activity, R.string.song_bottom_sheet_error_retrieving_artist, Toast.LENGTH_SHORT).show()
        }
    }

    // La hoja ya está cerrada: los avisos van a la actividad. La página de la lista quita la fila y deshace.
    private fun removeFromPlaylist() {
        val id = playlistId ?: return
        val song = song
        val index = position
        val activity = main
        val pageViewModel = ViewModelProvider(activity)[PlaylistPageViewModel::class.java]
        pageViewModel.removeSong(id, index, object : PlaylistRepository.AddToPlaylistCallback {
            override fun onSuccess() {
                val bind = activity.bind ?: return
                Snackbar.make(bind.playerBottomSheet, R.string.playlist_chooser_dialog_toast_remove_success, Snackbar.LENGTH_LONG)
                    .setAnchorView(activity.snackbarAnchor)
                    .setAction(R.string.song_bottom_sheet_undo) {
                        pageViewModel.restoreSong(id, song, index, object : PlaylistRepository.PlaylistActionCallback {
                            override fun onSuccess() {}
                            override fun onFailure() {
                                if (activity.bind == null) return
                                Toast.makeText(activity, R.string.song_bottom_sheet_undo_failure, Toast.LENGTH_SHORT).show()
                            }
                        })
                    }.show()
            }

            override fun onFailure() {
                if (activity.bind == null) return
                Toast.makeText(activity, R.string.playlist_chooser_dialog_toast_remove_failure, Toast.LENGTH_SHORT).show()
            }

            override fun onAllSkipped() {}
        })
    }
}
