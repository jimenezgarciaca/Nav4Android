package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.content.ComponentName
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import com.google.android.material.appbar.MaterialToolbar
import com.google.common.util.concurrent.ListenableFuture
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.databinding.FragmentLibraryBinding
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.repository.SongRepository
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.service.MediaService
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.library.LibraryActions
import io.github.jimenezgarciaca.nav4android.ui.library.LibraryScreen
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.viewmodel.LibraryViewModel
import java.util.concurrent.Executors

/**
 * Biblioteca (R3, propuesta A): Álbumes, Artistas, Géneros, Favoritos y Descargas y, debajo, las
 * listas. Fuera «Listas de reproducción» (las listas ya están aquí, con «Ver todo») y «Aleatorio»
 * (lo cubre la mezcla Descubrimiento del inicio).
 */
@UnstableApi
class LibraryFragment : Fragment(), LibraryActions {
    private var bind: FragmentLibraryBinding? = null
    private lateinit var libraryViewModel: LibraryViewModel
    private var mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>? = null
    private var refreshing by mutableStateOf(false)

    private val activity get() = requireActivity() as MainActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        libraryViewModel = ViewModelProvider(requireActivity())[LibraryViewModel::class.java]
        val binding = FragmentLibraryBinding.inflate(inflater, container, false)
        bind = binding
        binding.libraryComposeView.apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val playlists by libraryViewModel.allPlaylists.observeAsState()
                ScreenTheme {
                    LibraryScreen(playlists, refreshing, ::refresh, this@LibraryFragment)
                }
            }
        }
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        activity.setSupportActionBar(toolbar)
        activity.navigationController.setHamburgerMenuForLandscape(activity, toolbar)
        toolbar.overflowIcon?.setTint(resources.getColor(R.color.titleTextColor, null))
        libraryViewModel.allPlaylists.observe(viewLifecycleOwner) { refreshing = false }
    }

    override fun onStart() {
        super.onStart()
        activity.toggleBottomNavigationBarVisibilityOnOrientationChange()
        mediaBrowserListenableFuture = MediaBrowser.Builder(
            requireContext(),
            SessionToken(requireContext(), ComponentName(requireContext(), MediaService::class.java)),
        ).buildAsync()
    }

    override fun onResume() {
        super.onResume()
        // Una lista creada o editada en otra pantalla aparece al volver.
        libraryViewModel.refreshAllPlaylists(viewLifecycleOwner)
    }

    override fun onStop() {
        mediaBrowserListenableFuture?.let { MediaBrowser.releaseFuture(it) }
        super.onStop()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        bind = null
    }

    private fun refresh() {
        refreshing = true
        libraryViewModel.refreshAllPlaylists(viewLifecycleOwner)
    }

    // --- LibraryActions ---

    override fun openAlbums() = activity.navController.navigate(R.id.albumCatalogueFragment)

    override fun openArtists() = activity.navController.navigate(R.id.artistCatalogueFragment)

    override fun openGenres() = activity.navController.navigate(R.id.genreCatalogueFragment)

    override fun openFavorites() = activity.navController.navigate(R.id.favoritesFragment)

    override fun openDownloads() = activity.navController.navigate(R.id.downloadFragment)

    override fun openAllPlaylists() {
        val bundle = Bundle().apply { putString(Constants.PLAYLIST_ALL, Constants.PLAYLIST_ALL) }
        activity.navController.navigate(R.id.playlistCatalogueFragment, bundle)
    }

    override fun openPlaylist(playlist: Playlist) {
        activity.navController.navigate(R.id.playlistPageFragment, playlistBundle(playlist))
    }

    override fun playlistOptions(playlist: Playlist) {
        activity.navController.navigate(R.id.playlistRowBottomSheetDialog, playlistBundle(playlist))
    }

    override fun playFavorites() {
        playOnce(SongRepository().getStarredSongsOrEmpty(), shuffle = true, title = getString(R.string.library_title_favorites))
    }

    /** Todo lo descargado, al azar. La lectura de la tabla va fuera del hilo principal. */
    override fun playDownloads() {
        val title = getString(R.string.menu_download_label)
        Executors.newSingleThreadExecutor().also { executor ->
            executor.execute {
                val songs: List<Child> = DownloadRepository().getAllDownloads()
                executor.shutdown()
                view?.post { start(songs, true, title) }
            }
        }
    }

    override fun playPlaylist(playlist: Playlist) {
        val songs = PlaylistRepository().getPlaylistSongs(playlist.id)
        songs.observe(viewLifecycleOwner, object : Observer<List<Child>?> {
            override fun onChanged(value: List<Child>?) {
                songs.removeObserver(this)
                start(value.orEmpty(), false, playlist.name)
            }
        })
    }

    private fun playlistBundle(playlist: Playlist) = Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, playlist) }

    private fun playOnce(source: LiveData<List<Child>>, shuffle: Boolean, title: String) {
        source.observe(viewLifecycleOwner, object : Observer<List<Child>> {
            override fun onChanged(value: List<Child>) {
                source.removeObserver(this)
                start(value, shuffle, title)
            }
        })
    }

    private fun start(songs: List<Child>, shuffle: Boolean, title: String?) {
        if (!isAdded) return
        val playable = ArrayList(songs)
        MusicUtil.ratingFilter(playable)
        if (playable.isEmpty()) {
            Toast.makeText(requireContext(), R.string.home_mix_empty, Toast.LENGTH_SHORT).show()
            return
        }
        if (shuffle) playable.shuffle()
        MediaManager.startQueue(mediaBrowserListenableFuture, playable, 0, title)
        activity.setBottomSheetInPeek(true)
    }
}
