package io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.navigation.fragment.NavHostFragment
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.repository.SimilarRadio
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaylistChooserDialog
import io.github.jimenezgarciaca.nav4android.ui.sheet.OptionsSheetDialog
import io.github.jimenezgarciaca.nav4android.ui.sheet.SheetAction
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioReader
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioWriter
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.viewmodel.AlbumBottomSheetViewModel

/** Hoja de un álbum (R3). Las pistas llegan al abrirla; las opciones que las necesitan esperan a tenerlas. */
@UnstableApi
class AlbumBottomSheetDialog : OptionsSheetDialog() {
    private lateinit var album: AlbumID3
    private lateinit var viewModel: AlbumBottomSheetViewModel
    private var tracks: List<Child>? = null

    override fun setup(args: Bundle): Boolean {
        album = args.getParcelable(Constants.ALBUM_OBJECT) ?: return false
        viewModel = ViewModelProvider(requireActivity())[AlbumBottomSheetViewModel::class.java]
        viewModel.setAlbum(album)
        state.title = album.name.orEmpty()
        state.subtitle = album.artist.orEmpty()
        state.coverArtId = album.coverArtId
        state.favorite = FavoriteRegistry.resolve(FavoriteRegistry.Kind.ALBUM, album.id, album.starred != null)
        state.onFavorite = { viewModel.setFavorite() }
        state.quick = listOf(
            SheetAction(R.drawable.ic_skip_next, R.string.sheet_quick_next) { withTracks { MediaManager.enqueue(main.mediaBrowserListenableFuture, it, true); main.setBottomSheetInPeek(true) } },
            SheetAction(R.drawable.ic_queue, R.string.sheet_quick_queue) { withTracks { MediaManager.enqueue(main.mediaBrowserListenableFuture, it, false); main.setBottomSheetInPeek(true) } },
            SheetAction(R.drawable.ic_playlist_add, R.string.sheet_quick_playlist) { withTracks(::addToPlaylist) },
        )
        buildRows()
        return true
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (!::album.isInitialized) return
        viewModel.albumTracks.observe(viewLifecycleOwner) { tracks = it; buildRows() }
        MappingUtil.observeExternalAudioRefresh(viewLifecycleOwner) { buildRows() }
    }

    private fun buildRows() {
        val rows = mutableListOf(
            SheetAction(R.drawable.ic_radio, R.string.radio_album, ::radio),
            SheetAction(R.drawable.ic_shuffle, R.string.album_bottom_sheet_shuffle) { withTracks { start(it.shuffled()) } },
            SheetAction(R.drawable.ic_artists, R.string.album_bottom_sheet_go_to_artist, ::goToArtist),
            SheetAction(R.drawable.ic_download, R.string.album_bottom_sheet_download_all) { withTracks(::downloadAll) },
        )
        if (anyDownloaded()) rows += SheetAction(R.drawable.ic_delete, R.string.sheet_remove_downloads) { withTracks(::removeAll) }
        state.rows = rows
    }

    private fun anyDownloaded(): Boolean {
        val songs = tracks.orEmpty()
        if (songs.isEmpty()) return false
        return if (Preferences.getDownloadDirectoryUri() == null) {
            DownloadUtil.getDownloadTracker(requireContext()).areDownloaded(MappingUtil.mapDownloads(songs))
        } else songs.any { ExternalAudioReader.getUri(it) != null }
    }

    // La hoja se cierra al tocar; si las pistas aún no han llegado, se esperan en la actividad.
    private fun withTracks(action: (List<Child>) -> Unit) {
        tracks?.let { if (it.isNotEmpty()) action(it); return }
        val activity = main
        val live = viewModel.albumTracks
        live.observe(activity) { songs ->
            live.removeObservers(activity)
            if (!songs.isNullOrEmpty()) action(songs)
        }
    }

    private fun start(songs: List<Child>) {
        MediaManager.startQueue(main.mediaBrowserListenableFuture, songs, 0, album.name)
        main.setBottomSheetInPeek(true)
    }

    private fun radio() {
        Toast.makeText(main, R.string.radio_preparing, Toast.LENGTH_SHORT).show()
        MediaManager.startSimilarRadio(main.mediaBrowserListenableFuture,
            SimilarRadio.Seed.of(Constants.SeedType.ALBUM, album.id, album.artistId, album.name), null, null)
        main.setBottomSheetInPeek(true)
    }

    private fun addToPlaylist(songs: List<Child>) {
        PlaylistChooserDialog().apply { arguments = Bundle().apply { putParcelableArrayList(Constants.TRACKS_OBJECT, ArrayList(songs)) } }
            .show(main.supportFragmentManager, null)
    }

    private fun downloadAll(songs: List<Child>) {
        val context = main
        if (Preferences.getDownloadDirectoryUri() == null) {
            DownloadUtil.getDownloadTracker(context).download(MappingUtil.mapDownloads(songs), songs.map { Download(it) })
        } else {
            songs.forEach { ExternalAudioWriter.downloadToUserDirectory(context, it) }
        }
    }

    private fun removeAll(songs: List<Child>) {
        if (Preferences.getDownloadDirectoryUri() == null) {
            DownloadUtil.getDownloadTracker(main).remove(MappingUtil.mapDownloads(songs), songs.map { Download(it) })
        } else {
            songs.forEach { ExternalAudioReader.delete(it) }
        }
    }

    private fun goToArtist() {
        val nav = NavHostFragment.findNavController(this)
        val activity = main
        val live = viewModel.artist
        live.observe(activity) { artist ->
            live.removeObservers(activity)
            if (artist != null) nav.navigate(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist) })
            else Toast.makeText(activity, R.string.album_error_retrieving_artist, Toast.LENGTH_SHORT).show()
        }
    }
}
