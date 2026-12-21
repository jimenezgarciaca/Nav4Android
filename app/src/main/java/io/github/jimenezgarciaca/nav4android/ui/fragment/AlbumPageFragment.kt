package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.components.SongRow
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaylistChooserDialog
import io.github.jimenezgarciaca.nav4android.ui.dialog.RatingDialog
import io.github.jimenezgarciaca.nav4android.ui.page.AlbumHeader
import io.github.jimenezgarciaca.nav4android.ui.page.AlbumHeaderActions
import io.github.jimenezgarciaca.nav4android.ui.page.DiscHeader
import io.github.jimenezgarciaca.nav4android.ui.page.PageMenuItem
import io.github.jimenezgarciaca.nav4android.ui.page.PageScaffold
import io.github.jimenezgarciaca.nav4android.util.AssetLinkUtil
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioReader
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioWriter
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.viewmodel.AlbumPageViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaybackViewModel

/** Página de álbum entera en Compose (R3): cabecera, discos y pistas en una sola lista. */
@UnstableApi
class AlbumPageFragment : ComposePageFragment(), AlbumHeaderActions {
    private lateinit var viewModel: AlbumPageViewModel
    private lateinit var playback: PlaybackViewModel
    private var pendingArtist: LiveData<ArtistID3>? = null

    override fun setup(args: Bundle): Boolean {
        val album = args.getParcelable<AlbumID3>(Constants.ALBUM_OBJECT) ?: return false
        viewModel = ViewModelProvider(requireActivity())[AlbumPageViewModel::class.java]
        playback = ViewModelProvider(requireActivity())[PlaybackViewModel::class.java]
        viewModel.setAlbum(viewLifecycleOwner, album)
        return true
    }

    override fun onStart() {
        super.onStart()
        MediaManager.registerPlaybackObserver(browserFuture, playback)
    }

    override fun onDestroyView() {
        pendingArtist?.removeObservers(viewLifecycleOwner)
        pendingArtist = null
        super.onDestroyView()
    }

    @Composable
    override fun Screen() {
        val album by viewModel.album.observeAsState()
        val info by viewModel.albumInfo.observeAsState()
        val songs by viewModel.albumSongLiveList.observeAsState()
        val playingId by playback.currentSongId.observeAsState()
        val context = LocalContext.current
        val tracks = songs.orEmpty()
        val downloaded = remember(tracks) { downloadedIds(tracks) }
        val multiDisc = remember(tracks) { tracks.mapNotNull { it.discNumber }.distinct().size > 1 }
        val a = album
        PageScaffold(a?.name.orEmpty(), ::back, listOf(
            PageMenuItem(R.string.sheet_quick_next) { enqueue(true) },
            PageMenuItem(R.string.sheet_quick_queue) { enqueue(false) },
            PageMenuItem(R.string.sheet_quick_playlist, onClick = ::addToPlaylist),
            PageMenuItem(R.string.track_info_rate, onClick = ::rate),
        )) {
            if (a != null) item("header") { AlbumHeader(a, info, songs, this@AlbumPageFragment) }
            itemsIndexed(tracks, key = { i, s -> "${s.id}-$i" }) { i, song ->
                if (multiDisc && (i == 0 || tracks[i - 1].discNumber != song.discNumber)) {
                    val disc = song.discNumber?.toString().orEmpty()
                    val name = a?.discTitles?.firstOrNull { it.disc == song.discNumber }?.title
                    DiscHeader(if (!name.isNullOrEmpty()) context.getString(R.string.disc_titlefull, disc, name)
                        else context.getString(R.string.disc_titleless, disc))
                }
                SongRow(song, song.id == playingId,
                    onClick = { start(MusicUtil.limitPlayableMedia(tracks, i), MusicUtil.getPlayableMediaPosition(tracks, i), a?.name) },
                    onOptions = {
                        activity.navController.navigate(R.id.songBottomSheetDialog, Bundle().apply {
                            putParcelable(Constants.TRACK_OBJECT, song)
                            putInt(Constants.ITEM_POSITION, i)
                        })
                    },
                    subtitle = song.artist.takeIf { !it.isNullOrEmpty() && it != a?.artist },
                    trackNumber = MusicUtil.getReadableTrackNumber(context, song.track),
                    downloaded = song.id in downloaded)
            }
        }
    }

    private fun downloadedIds(songs: List<Child>): Set<String> = if (Preferences.getDownloadDirectoryUri() == null) {
        val tracker = DownloadUtil.getDownloadTracker(requireContext())
        songs.filter { tracker.isDownloaded(it.id) }.mapTo(HashSet()) { it.id }
    } else {
        songs.filter { ExternalAudioReader.getUri(it) != null }.mapTo(HashSet()) { it.id }
    }

    private fun songs(): List<Child> = viewModel.albumSongLiveList.value.orEmpty()

    override fun onPlay() = start(songs(), 0, viewModel.album.value?.name)
    override fun onShuffle() = start(songs().shuffled(), 0, viewModel.album.value?.name)
    override fun onFavorite() = viewModel.setFavorite()
    override fun onDownload() = downloadAlbum()

    override fun onArtist() {
        pendingArtist?.removeObservers(viewLifecycleOwner)
        val live = viewModel.artist
        pendingArtist = live
        live.observe(viewLifecycleOwner) { artist ->
            live.removeObservers(viewLifecycleOwner)
            pendingArtist = null
            if (artist == null) {
                Toast.makeText(requireContext(), R.string.album_error_retrieving_artist, Toast.LENGTH_SHORT).show()
                return@observe
            }
            activity.navController.navigate(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist.strippedForNav()) })
        }
    }

    override fun onYear(year: Int) {
        if (year <= 0) return
        AssetLinkUtil.buildAssetLink(AssetLinkUtil.TYPE_YEAR, year.toString())?.let { activity.openAssetLink(it) }
    }

    private fun enqueue(next: Boolean) {
        val list = songs()
        if (list.isEmpty()) return
        MediaManager.enqueue(browserFuture, list, next)
        activity.setBottomSheetInPeek(true)
    }

    private fun addToPlaylist() {
        val list = songs()
        if (list.isEmpty()) return
        PlaylistChooserDialog().apply { arguments = Bundle().apply { putParcelableArrayList(Constants.TRACKS_OBJECT, ArrayList(list)) } }
            .show(activity.supportFragmentManager, null)
    }

    private fun rate() {
        val album = viewModel.album.value ?: return
        RatingDialog().apply { arguments = Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album.strippedForNav()) } }
            .show(activity.supportFragmentManager, null)
    }

    private fun downloadAlbum() {
        val list = songs()
        if (list.isEmpty()) return
        if (Preferences.getDownloadDirectoryUri() == null) {
            DownloadUtil.getDownloadTracker(requireContext()).download(MappingUtil.mapDownloads(list), list.map { Download(it) })
        } else {
            list.forEach { ExternalAudioWriter.downloadToUserDirectory(requireContext(), it) }
        }
        Toast.makeText(requireContext(), R.string.album_page_download_started, Toast.LENGTH_SHORT).show()
    }
}
