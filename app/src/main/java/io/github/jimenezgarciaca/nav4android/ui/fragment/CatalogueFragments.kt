package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.content.ComponentName
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.Fragment
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.service.MediaService
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Genre
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.ui.PlaybackShortcuts
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.catalogue.AlbumGrid
import io.github.jimenezgarciaca.nav4android.ui.catalogue.ArtistGrid
import io.github.jimenezgarciaca.nav4android.ui.catalogue.CatalogueScaffold
import io.github.jimenezgarciaca.nav4android.ui.catalogue.GenreGrid
import io.github.jimenezgarciaca.nav4android.ui.catalogue.PlaylistList
import io.github.jimenezgarciaca.nav4android.ui.catalogue.SortOption
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.viewmodel.AlbumCatalogueViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.ArtistCatalogueViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.CatalogueViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.GenreCatalogueViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaylistCatalogueViewModel

/** Base de los catálogos en Compose (R3): ViewModel de la actividad, navegador multimedia y marco común. */
@UnstableApi
abstract class CatalogueFragment<VM : CatalogueViewModel<*>>(private val vmClass: Class<VM>) : Fragment() {
    protected val activity get() = requireActivity() as MainActivity
    protected lateinit var viewModel: VM
    protected var mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[vmClass]
        // Visita nueva (no vuelta atrás ni restauración): sin filtro.
        if (savedInstanceState == null) viewModel.startVisit()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { ScreenTheme { Screen() } }
        }

    @Composable
    protected abstract fun Screen()

    override fun onStart() {
        super.onStart()
        mediaBrowserListenableFuture = MediaBrowser.Builder(
            requireContext(),
            SessionToken(requireContext(), ComponentName(requireContext(), MediaService::class.java)),
        ).buildAsync()
    }

    override fun onStop() {
        mediaBrowserListenableFuture?.let { MediaBrowser.releaseFuture(it) }
        super.onStop()
    }

    protected fun back() {
        activity.navController.navigateUp()
    }

    protected fun albumBundle(album: AlbumID3) = Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album.strippedForNav()) }
    protected fun artistBundle(artist: ArtistID3) = Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist.strippedForNav()) }
}

@UnstableApi
class AlbumCatalogueFragment : CatalogueFragment<AlbumCatalogueViewModel>(AlbumCatalogueViewModel::class.java) {
    @Composable
    override fun Screen() {
        val albums by viewModel.shown.collectAsState()
        val filter by viewModel.filter.collectAsState()
        val sort by viewModel.sort.collectAsState()
        val loading by viewModel.loading.collectAsState()
        CatalogueScaffold(stringResource(R.string.album_catalogue_title), filter, viewModel::setFilter, sort, SORTS, viewModel::setSort, ::back,
            loading, albums.isEmpty()) {
            AlbumGrid(albums,
                open = { activity.navController.navigate(R.id.albumPageFragment, albumBundle(it)) },
                play = { PlaybackShortcuts.playAlbum(activity, mediaBrowserListenableFuture, it) },
                options = { activity.navController.navigate(R.id.albumBottomSheetDialog, albumBundle(it)) })
        }
    }

    private companion object {
        val SORTS = listOf(
            SortOption(Constants.ALBUM_ORDER_BY_NAME, R.string.menu_sort_name),
            SortOption(Constants.ALBUM_ORDER_BY_ARTIST, R.string.menu_sort_artist),
            SortOption(Constants.ALBUM_ORDER_BY_YEAR, R.string.menu_sort_year),
            SortOption(Constants.ALBUM_ORDER_BY_RANDOM, R.string.menu_sort_random),
            SortOption(Constants.ALBUM_ORDER_BY_RECENTLY_ADDED, R.string.menu_sort_recently_added),
            SortOption(Constants.ALBUM_ORDER_BY_RECENTLY_PLAYED, R.string.menu_sort_recently_played),
            SortOption(Constants.ALBUM_ORDER_BY_MOST_PLAYED, R.string.menu_sort_most_played),
        )
    }
}

@UnstableApi
class ArtistCatalogueFragment : CatalogueFragment<ArtistCatalogueViewModel>(ArtistCatalogueViewModel::class.java) {
    @Composable
    override fun Screen() {
        val artists by viewModel.shown.collectAsState()
        val filter by viewModel.filter.collectAsState()
        val sort by viewModel.sort.collectAsState()
        val loading by viewModel.loading.collectAsState()
        CatalogueScaffold(stringResource(R.string.artist_catalogue_title), filter, viewModel::setFilter, sort, SORTS, viewModel::setSort, ::back,
            loading, artists.isEmpty()) {
            ArtistGrid(artists,
                open = { activity.navController.navigate(R.id.artistPageFragment, artistBundle(it)) },
                options = { activity.navController.navigate(R.id.artistBottomSheetDialog, artistBundle(it)) })
        }
    }

    private companion object {
        val SORTS = listOf(
            SortOption(Constants.ARTIST_ORDER_BY_NAME, R.string.menu_sort_name),
            SortOption(Constants.ARTIST_ORDER_BY_RANDOM, R.string.menu_sort_random),
            SortOption(Constants.ARTIST_ORDER_BY_ALBUM_COUNT, R.string.menu_sort_album_count),
        )
    }
}

@UnstableApi
class GenreCatalogueFragment : CatalogueFragment<GenreCatalogueViewModel>(GenreCatalogueViewModel::class.java) {
    @Composable
    override fun Screen() {
        val genres by viewModel.shown.collectAsState()
        val filter by viewModel.filter.collectAsState()
        val sort by viewModel.sort.collectAsState()
        val loading by viewModel.loading.collectAsState()
        CatalogueScaffold(stringResource(R.string.genre_catalogue_title), filter, viewModel::setFilter, sort, SORTS, viewModel::setSort, ::back,
            loading, genres.isEmpty(),
            extra = {
                IconButton(onClick = { activity.navController.navigate(R.id.filterFragment) }) {
                    Icon(painterResource(R.drawable.ic_filter_list), contentDescription = stringResource(R.string.filter_title_expanded))
                }
            }) {
            GenreGrid(genres, open = ::openGenre)
        }
    }

    private fun openGenre(genre: Genre) {
        val bundle = Bundle().apply {
            putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE)
            putString(Constants.ALBUM_BY_GENRE, Constants.ALBUM_BY_GENRE)
            putParcelable(Constants.GENRE_OBJECT, genre)
        }
        activity.navController.navigate(R.id.albumListPageFragment, bundle)
    }

    private companion object {
        val SORTS = listOf(
            SortOption(Constants.GENRE_ORDER_BY_NAME, R.string.menu_sort_name),
            SortOption(Constants.GENRE_ORDER_BY_RANDOM, R.string.menu_sort_random),
        )
    }
}

@UnstableApi
class PlaylistCatalogueFragment : CatalogueFragment<PlaylistCatalogueViewModel>(PlaylistCatalogueViewModel::class.java) {
    @Composable
    override fun Screen() {
        val playlists by viewModel.shown.collectAsState()
        val filter by viewModel.filter.collectAsState()
        val sort by viewModel.sort.collectAsState()
        val loading by viewModel.loading.collectAsState()
        CatalogueScaffold(stringResource(R.string.playlist_catalogue_title), filter, viewModel::setFilter, sort, SORTS, viewModel::setSort, ::back,
            loading && playlists.isEmpty(), playlists.isEmpty()) {
            PlaylistList(playlists, open = ::openPlaylist, play = ::playPlaylist,
                options = { activity.navController.navigate(R.id.playlistRowBottomSheetDialog, playlistBundle(it)) })
        }
    }

    private fun playlistBundle(playlist: Playlist) = Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, playlist) }

    private fun openPlaylist(playlist: Playlist) {
        val bundle = playlistBundle(playlist).apply { putBoolean("is_offline", false) }
        activity.navController.navigate(R.id.playlistPageFragment, bundle)
    }

    private fun playPlaylist(playlist: Playlist) {
        val songs = PlaylistRepository().getPlaylistSongs(playlist.id)
        songs.observe(viewLifecycleOwner, object : Observer<List<Child>?> {
            override fun onChanged(value: List<Child>?) {
                songs.removeObserver(this)
                if (!isAdded) return
                val playable = ArrayList(value.orEmpty())
                MusicUtil.ratingFilter(playable)
                if (playable.isEmpty()) {
                    Toast.makeText(requireContext(), R.string.home_mix_empty, Toast.LENGTH_SHORT).show()
                    return
                }
                MediaManager.startQueue(mediaBrowserListenableFuture, playable, 0, playlist.name)
                activity.setBottomSheetInPeek(true)
            }
        })
    }

    private companion object {
        val SORTS = listOf(
            SortOption(Constants.PLAYLIST_ORDER_BY_NAME, R.string.menu_sort_name),
            SortOption(Constants.PLAYLIST_ORDER_BY_RANDOM, R.string.menu_sort_random),
            SortOption(Constants.PLAYLIST_ORDER_BY_PINNED, R.string.playlist_sort_pinned),
            SortOption(Constants.PLAYLIST_ORDER_BY_DATE, R.string.menu_sort_date_created),
            SortOption(Constants.PLAYLIST_ORDER_BY_SONGS, R.string.menu_sort_song_count),
            SortOption(Constants.PLAYLIST_ORDER_BY_LAST_PLAYED, R.string.playlist_sort_last_played),
            SortOption(Constants.PLAYLIST_ORDER_BY_LAST_UPDATED, R.string.playlist_sort_last_updated),
            SortOption(Constants.PLAYLIST_ORDER_BY_BOTH, R.string.playlist_sort_both),
        )
    }
}
