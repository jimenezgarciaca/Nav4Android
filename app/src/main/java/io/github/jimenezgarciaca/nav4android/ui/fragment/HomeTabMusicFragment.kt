package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.content.ComponentName
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import io.github.jimenezgarciaca.nav4android.repository.AlbumRepository
import io.github.jimenezgarciaca.nav4android.repository.SimilarRadio
import io.github.jimenezgarciaca.nav4android.repository.SongRepository
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.service.MediaService
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.home.HomeActions
import io.github.jimenezgarciaca.nav4android.ui.home.HomeMix
import io.github.jimenezgarciaca.nav4android.ui.home.HomeScreen
import io.github.jimenezgarciaca.nav4android.ui.home.HomeState
import io.github.jimenezgarciaca.nav4android.ui.theme.AppTheme
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.viewmodel.HomeViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.MainViewModel

/**
 * Inicio (R3, propuesta A): accesos rápidos (Favoritos y lo escuchado hace poco), tus mezclas,
 * añadidos recientemente y más escuchados. Cada casilla y carátula lleva un botón que la hace sonar;
 * el resto abre la página. La pantalla es Compose dentro del fragmento: la navegación no cambia.
 */
@UnstableApi
class HomeTabMusicFragment : Fragment(), HomeActions {
    private lateinit var homeViewModel: HomeViewModel
    private lateinit var mainViewModel: MainViewModel
    private var mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>? = null

    private val activity get() = requireActivity() as MainActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        homeViewModel = ViewModelProvider(requireActivity())[HomeViewModel::class.java]
        mainViewModel = ViewModelProvider(requireActivity())[MainViewModel::class.java]
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val recent by homeViewModel.recentAlbums.collectAsState()
                val newest by homeViewModel.newestAlbums.collectAsState()
                val frequent by homeViewModel.frequentAlbums.collectAsState()
                val refreshing by homeViewModel.refreshing.collectAsState()
                val mixes = remember(recent, frequent) { buildMixes(frequent, recent) }
                AppTheme {
                    HomeScreen(
                        state = HomeState(recent, mixes, newest, frequent, refreshing),
                        actions = this@HomeTabMusicFragment,
                        onRefresh = homeViewModel::refresh,
                        quickAccessSlots = HomeViewModel.QUICK_ACCESS_ALBUMS + 1,
                    )
                }
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Al cambiar de biblioteca en la barra superior se vuelve a cargar.
        mainViewModel.activeMusicFolderId.observe(viewLifecycleOwner) { homeViewModel.loadIfNeeded() }
        homeViewModel.loadIfNeeded()
    }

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

    /**
     * Mezcla de favoritos, descubrimiento y una radio por cada artista de los álbumes más escuchados
     * (y, si faltan, de los escuchados hace poco). Sin recopilatorios: su radio no tendría sentido.
     */
    private fun buildMixes(frequent: List<AlbumID3>?, recent: List<AlbumID3>?): List<HomeMix> {
        val mixes = mutableListOf(
            HomeMix(HomeMix.Kind.FAVORITES, getString(R.string.home_mix_favorites_title), getString(R.string.home_mix_favorites_subtitle)),
            HomeMix(HomeMix.Kind.DISCOVERY, getString(R.string.home_mix_discovery_title), getString(R.string.home_mix_discovery_subtitle)),
        )
        val seen = LinkedHashSet<String>()
        for (album in frequent.orEmpty() + recent.orEmpty()) {
            if (seen.size >= MAX_ARTIST_MIXES) break
            val artistId = album.artistId
            if (artistId.isNullOrEmpty()) continue
            if (album.isCompilation == true || SimilarRadio.isVariousArtists(album.artist)) continue
            if (!seen.add(artistId)) continue
            val artist = album.artist.orEmpty()
            mixes += HomeMix(
                HomeMix.Kind.ARTIST,
                getString(R.string.home_mix_artist_title, artist),
                getString(R.string.home_mix_artist_subtitle, artist),
                album.coverArtId, artistId, artist,
            )
        }
        return mixes
    }

    // --- HomeActions ---

    override fun openFavorites() {
        activity.navController.navigate(R.id.favoritesFragment)
    }

    override fun playFavorites() {
        playOnce(SongRepository().getStarredSongsOrEmpty(), shuffle = true, title = getString(R.string.library_title_favorites))
    }

    override fun openAlbum(album: AlbumID3) {
        val bundle = Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album.strippedForNav()) }
        activity.navController.navigate(R.id.albumPageFragment, bundle)
    }

    override fun playAlbum(album: AlbumID3) {
        val title = album.name
        AlbumRepository().getAlbumTracks(album.id) { songs ->
            if (!isAdded) return@getAlbumTracks
            if (songs.isEmpty()) {
                showNothingToPlay()
                return@getAlbumTracks
            }
            MediaManager.startQueue(mediaBrowserListenableFuture, songs, 0, title)
            activity.setBottomSheetInPeek(true)
        }
    }

    override fun albumOptions(album: AlbumID3) {
        val bundle = Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album.strippedForNav()) }
        activity.navController.navigate(R.id.albumBottomSheetDialog, bundle)
    }

    override fun playMix(mix: HomeMix) {
        when (mix.kind) {
            HomeMix.Kind.FAVORITES -> playOnce(SongRepository().getStarredSongsOrEmpty(), true, mix.title)
            HomeMix.Kind.DISCOVERY -> playOnce(SongRepository().getRandomSampleOrEmpty(DISCOVERY_SIZE, null), false, mix.title)
            HomeMix.Kind.ARTIST -> {
                val artistId = mix.artistId ?: return
                MediaManager.startSimilarRadio(
                    mediaBrowserListenableFuture,
                    SimilarRadio.Seed.of(Constants.SeedType.ARTIST, artistId, artistId, mix.artistName),
                    null,
                    null,
                )
                activity.setBottomSheetInPeek(true)
            }
        }
    }

    override fun seeAll(key: String) {
        val bundle = Bundle().apply { putString(key, key) }
        activity.navController.navigate(R.id.albumListPageFragment, bundle)
    }

    /** Reproduce la lista que llega (una sola emisión), barajada si se pide. */
    private fun playOnce(source: LiveData<List<Child>>, shuffle: Boolean, title: String) {
        source.observe(viewLifecycleOwner, object : Observer<List<Child>> {
            override fun onChanged(value: List<Child>) {
                source.removeObserver(this)
                val playable = ArrayList(value)
                MusicUtil.ratingFilter(playable)
                if (playable.isEmpty()) {
                    showNothingToPlay()
                    return
                }
                if (shuffle) playable.shuffle()
                MediaManager.startQueue(mediaBrowserListenableFuture, playable, 0, title)
                activity.setBottomSheetInPeek(true)
            }
        })
    }

    private fun showNothingToPlay() {
        context?.let { Toast.makeText(it, R.string.home_mix_empty, Toast.LENGTH_SHORT).show() }
    }

    private companion object {
        const val MAX_ARTIST_MIXES = 4
        const val DISCOVERY_SIZE = 50
    }
}
