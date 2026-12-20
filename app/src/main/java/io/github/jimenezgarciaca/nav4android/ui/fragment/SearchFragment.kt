package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.content.ComponentName
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.service.MediaService
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.PlaybackShortcuts
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.search.SearchActions
import io.github.jimenezgarciaca.nav4android.ui.search.SearchScreen
import io.github.jimenezgarciaca.nav4android.ui.search.SearchState
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaybackViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.SearchFilter
import io.github.jimenezgarciaca.nav4android.viewmodel.SearchViewModel

/** Búsqueda (R3, propuesta A) en Compose. */
@UnstableApi
class SearchFragment : Fragment(), SearchActions {
    private val activity get() = requireActivity() as MainActivity
    private lateinit var searchViewModel: SearchViewModel
    private lateinit var playbackViewModel: PlaybackViewModel
    private var mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        searchViewModel = ViewModelProvider(requireActivity())[SearchViewModel::class.java]
        playbackViewModel = ViewModelProvider(requireActivity())[PlaybackViewModel::class.java]
        val focusOnStart = searchViewModel.results.value == null && searchViewModel.query.value.isEmpty()
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val query by searchViewModel.query.collectAsState()
                val filter by searchViewModel.filter.collectAsState()
                val results by searchViewModel.results.collectAsState()
                val loading by searchViewModel.loading.collectAsState()
                val recent by searchViewModel.recent.collectAsState()
                val playingId by playbackViewModel.currentSongId.observeAsState()
                ScreenTheme {
                    SearchScreen(
                        SearchState(query, filter, results, loading, recent, playingId, focusOnStart),
                        this@SearchFragment,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Buscar es una sección de la barra inferior.
        activity.toggleBottomNavigationBarVisibilityOnOrientationChange()
        mediaBrowserListenableFuture = MediaBrowser.Builder(
            requireContext(),
            SessionToken(requireContext(), ComponentName(requireContext(), MediaService::class.java)),
        ).buildAsync()
        MediaManager.registerPlaybackObserver(mediaBrowserListenableFuture, playbackViewModel)
    }

    override fun onStop() {
        mediaBrowserListenableFuture?.let { MediaBrowser.releaseFuture(it) }
        super.onStop()
    }

    override fun onQueryChange(text: String) = searchViewModel.onQueryChange(text)
    override fun onSubmit() = searchViewModel.submit()
    override fun onRecent(search: String) = searchViewModel.submit(search)
    override fun onDeleteRecent(search: String) = searchViewModel.deleteRecent(search)
    override fun onFilter(filter: SearchFilter) = searchViewModel.setFilter(filter)

    override fun openArtist(artist: ArtistID3) {
        searchViewModel.rememberCurrent()
        activity.navController.navigate(R.id.artistPageFragment, artistBundle(artist))
    }

    override fun artistOptions(artist: ArtistID3) {
        activity.navController.navigate(R.id.artistBottomSheetDialog, artistBundle(artist))
    }

    /** Las populares del artista; si el servidor no da ninguna, canciones suyas al azar. */
    override fun playArtist(artist: ArtistID3) {
        searchViewModel.rememberCurrent()
        val repository = ArtistRepository()
        playOnce(repository.getTopSongs(artist.name, TOP_SONGS), artist.name) {
            playOnce(repository.getRandomSong(artist, RANDOM_SONGS), artist.name, null)
        }
    }

    override fun openAlbum(album: AlbumID3) {
        searchViewModel.rememberCurrent()
        activity.navController.navigate(R.id.albumPageFragment, albumBundle(album))
    }

    override fun playAlbum(album: AlbumID3) {
        searchViewModel.rememberCurrent()
        PlaybackShortcuts.playAlbum(activity, mediaBrowserListenableFuture, album)
    }

    override fun albumOptions(album: AlbumID3) {
        activity.navController.navigate(R.id.albumBottomSheetDialog, albumBundle(album))
    }

    override fun playSong(songs: List<Child>, index: Int) {
        searchViewModel.rememberCurrent()
        MediaManager.startQueue(
            mediaBrowserListenableFuture,
            ArrayList(MusicUtil.limitPlayableMedia(songs, index)),
            MusicUtil.getPlayableMediaPosition(songs, index),
        )
        activity.setBottomSheetInPeek(true)
    }

    override fun songOptions(song: Child, index: Int) {
        val bundle = Bundle().apply {
            putParcelable(Constants.TRACK_OBJECT, song)
            putInt(Constants.ITEM_POSITION, index)
        }
        activity.navController.navigate(R.id.songBottomSheetDialog, bundle)
    }

    private fun playOnce(source: LiveData<List<Child>>, title: String?, onEmpty: (() -> Unit)?) {
        source.observe(viewLifecycleOwner, object : Observer<List<Child>> {
            override fun onChanged(value: List<Child>) {
                source.removeObserver(this)
                val playable = ArrayList(value)
                MusicUtil.ratingFilter(playable)
                if (playable.isEmpty()) {
                    if (onEmpty != null) onEmpty() else showNothingToPlay()
                    return
                }
                MediaManager.startQueue(mediaBrowserListenableFuture, playable, 0, title)
                activity.setBottomSheetInPeek(true)
            }
        })
    }

    private fun showNothingToPlay() {
        context?.let { Toast.makeText(it, R.string.home_mix_empty, Toast.LENGTH_SHORT).show() }
    }

    private fun artistBundle(artist: ArtistID3) = Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist.strippedForNav()) }
    private fun albumBundle(album: AlbumID3) = Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album.strippedForNav()) }

    private companion object {
        const val TOP_SONGS = 20
        const val RANDOM_SONGS = 50
    }
}
