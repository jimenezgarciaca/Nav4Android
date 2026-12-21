package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.repository.SongRepository
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.service.MediaService
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.PlaybackShortcuts
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.catalogue.AlbumGrid
import io.github.jimenezgarciaca.nav4android.ui.catalogue.ArtistGrid
import io.github.jimenezgarciaca.nav4android.ui.catalogue.CatalogueScaffold
import io.github.jimenezgarciaca.nav4android.ui.catalogue.CatalogueSort
import io.github.jimenezgarciaca.nav4android.ui.catalogue.SortOption
import io.github.jimenezgarciaca.nav4android.ui.components.SongRow
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioReader
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioWriter
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.viewmodel.AlbumListPageViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.ArtistListPageViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaybackViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.SongListPageViewModel
import java.util.concurrent.Executors

/** Base de las páginas de lista en Compose (R3): navegador multimedia y vista Compose. */
@UnstableApi
abstract class ComposePageFragment : Fragment() {
    protected val activity get() = requireActivity() as MainActivity
    protected var browserFuture: ListenableFuture<MediaBrowser>? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val args = arguments
        if (args == null || !setup(args)) {
            activity.navController.navigateUp()
            return View(requireContext())
        }
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { ScreenTheme { Screen() } }
        }
    }

    /** false si faltan argumentos: se vuelve atrás. */
    protected abstract fun setup(args: Bundle): Boolean

    @Composable
    protected abstract fun Screen()

    override fun onStart() {
        super.onStart()
        browserFuture = MediaBrowser.Builder(requireContext(), SessionToken(requireContext(), ComponentName(requireContext(), MediaService::class.java))).buildAsync()
    }

    override fun onStop() {
        browserFuture?.let { MediaBrowser.releaseFuture(it) }
        super.onStop()
    }

    protected fun back() {
        activity.navController.navigateUp()
    }

    protected fun start(songs: List<Child>, index: Int = 0, title: String? = null) {
        if (songs.isEmpty()) return
        MediaManager.startQueue(browserFuture, songs, index, title)
        activity.setBottomSheetInPeek(true)
    }
}

/** Álbumes de un género, recientes, más escuchados, favoritos o de una lista dada (R3). */
@UnstableApi
class AlbumListPageFragment : ComposePageFragment() {
    private lateinit var viewModel: AlbumListPageViewModel
    private var title = ""
    private var showCount = false

    override fun setup(args: Bundle): Boolean {
        viewModel = ViewModelProvider(this)[AlbumListPageViewModel::class.java]
        when {
            args.getString(Constants.ALBUM_RECENTLY_PLAYED) != null -> set(Constants.ALBUM_RECENTLY_PLAYED, getString(R.string.album_list_page_recently_played), true)
            args.getString(Constants.ALBUM_MOST_PLAYED) != null -> set(Constants.ALBUM_MOST_PLAYED, getString(R.string.album_list_page_most_played), true)
            args.getString(Constants.ALBUM_RECENTLY_ADDED) != null -> set(Constants.ALBUM_RECENTLY_ADDED, getString(R.string.album_list_page_recently_added), true)
            args.getString(Constants.ALBUM_STARRED) != null -> set(Constants.ALBUM_STARRED, getString(R.string.album_list_page_starred), true)
            args.getString(Constants.ALBUM_NEW_RELEASES) != null -> set(Constants.ALBUM_NEW_RELEASES, getString(R.string.album_list_page_new_releases), false)
            args.getString(Constants.ALBUM_BY_GENRE) != null && args.getParcelable<io.github.jimenezgarciaca.nav4android.subsonic.models.Genre>(Constants.GENRE_OBJECT) != null -> {
                viewModel.genre = args.getParcelable(Constants.GENRE_OBJECT)
                set(Constants.ALBUM_BY_GENRE, viewModel.genre.genre.orEmpty(), false)
            }
            args.getParcelableArrayList<AlbumID3>(Constants.ALBUMS_OBJECT) != null -> {
                viewModel.albums = args.getParcelableArrayList(Constants.ALBUMS_OBJECT)
                set(args.getString(Constants.ALBUM_LIST_TITLE, ""), args.getString(Constants.ALBUM_LIST_TITLE, ""), false)
            }
            args.getParcelable<ArtistID3>(Constants.ARTIST_OBJECT) != null -> {
                viewModel.artist = args.getParcelable(Constants.ARTIST_OBJECT)
                set(Constants.ALBUM_FROM_ARTIST, viewModel.artist.name.orEmpty(), false)
            }
            else -> return false
        }
        return true
    }

    private fun set(key: String, shown: String, count: Boolean) {
        viewModel.title = key
        title = shown
        showCount = count
    }

    @Composable
    override fun Screen() {
        val live = remember { viewModel.getAlbumList(viewLifecycleOwner) }
        val albums by live.observeAsState(emptyList())
        var filter by rememberSaveable { mutableStateOf("") }
        var sort by rememberSaveable { mutableStateOf(CatalogueSort.ORIGINAL) }
        var mixing by remember { mutableStateOf(false) }
        val shown = remember(albums, filter, sort) { CatalogueSort.filter(CatalogueSort.albums(albums.orEmpty(), sort), filter) { it.name } }
        val sorts = if (viewModel.title == Constants.ALBUM_STARRED) listOf(
            SortOption(CatalogueSort.ORIGINAL, R.string.sort_default),
            SortOption(Constants.ALBUM_ORDER_BY_NAME, R.string.menu_sort_name),
            SortOption(Constants.ALBUM_ORDER_BY_MOST_RECENTLY_STARRED, R.string.menu_sort_most_recently_starred),
            SortOption(Constants.ALBUM_ORDER_BY_LEAST_RECENTLY_STARRED, R.string.menu_sort_least_recently_starred),
        ) else emptyList()
        CatalogueScaffold(title, filter, { filter = it }, sort, sorts, { sort = it }, ::back, loading = false, empty = false,
            extra = {
                if (showCount && albums.orEmpty().isNotEmpty()) {
                    val n = albums.orEmpty().size
                    Text(if (n < viewModel.maxNumber || viewModel.title == Constants.ALBUM_STARRED) getString(R.string.generic_list_page_count, n)
                        else getString(R.string.generic_list_page_count_unknown, viewModel.maxNumber),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 8.dp))
                }
                if (viewModel.title == Constants.ALBUM_BY_GENRE) {
                    FilledTonalButton(onClick = { mixing = true; playGenreMix { mixing = false } }, enabled = !mixing) {
                        Icon(painterResource(R.drawable.ic_shuffle), contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.genre_play_mix), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }) {
            AlbumGrid(shown,
                open = { activity.navController.navigate(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, it.strippedForNav()) }) },
                play = { PlaybackShortcuts.playAlbum(activity, browserFuture, it) },
                options = { activity.navController.navigate(R.id.albumBottomSheetDialog, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, it.strippedForNav()) }) })
        }
    }

    // Género: "Mezcla" con 100 canciones al azar del género.
    private fun playGenreMix(done: () -> Unit) {
        val genre = viewModel.genre?.genre ?: return done()
        val live = SongRepository().getRandomSampleOrEmpty(GENRE_MIX_SIZE, genre)
        live.observe(viewLifecycleOwner) { songs ->
            live.removeObservers(viewLifecycleOwner)
            done()
            if (songs.isNullOrEmpty()) Toast.makeText(requireContext(), R.string.genre_mix_error, Toast.LENGTH_SHORT).show()
            else start(songs, 0, genre)
        }
    }

    private companion object {
        const val GENRE_MIX_SIZE = 100
    }
}

/** Artistas favoritos (R3). */
@UnstableApi
class ArtistListPageFragment : ComposePageFragment() {
    private lateinit var viewModel: ArtistListPageViewModel

    override fun setup(args: Bundle): Boolean {
        if (args.getString(Constants.ARTIST_STARRED) == null) return false
        viewModel = ViewModelProvider(this)[ArtistListPageViewModel::class.java]
        viewModel.title = Constants.ARTIST_STARRED
        return true
    }

    @Composable
    override fun Screen() {
        val live = remember { viewModel.getArtistList(viewLifecycleOwner) }
        val artists by live.observeAsState(emptyList())
        var filter by rememberSaveable { mutableStateOf("") }
        var sort by rememberSaveable { mutableStateOf(Constants.ARTIST_ORDER_BY_NAME) }
        val shown = remember(artists, filter, sort) { CatalogueSort.filter(CatalogueSort.artists(artists.orEmpty(), sort), filter) { it.name } }
        CatalogueScaffold(stringResource(R.string.artist_list_page_starred), filter, { filter = it }, sort, SORTS, { sort = it }, ::back,
            loading = false, empty = false,
            extra = {
                Text(getString(R.string.generic_list_page_count, artists.orEmpty().size), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
            }) {
            ArtistGrid(shown,
                open = { activity.navController.navigate(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, it.strippedForNav()) }) },
                options = { activity.navController.navigate(R.id.artistBottomSheetDialog, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, it.strippedForNav()) }) })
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

/** Canciones favoritas, populares de un artista, por géneros, por año o al azar (R3). */
@UnstableApi
class SongListPageFragment : ComposePageFragment() {
    private lateinit var viewModel: SongListPageViewModel
    private lateinit var playback: PlaybackViewModel
    private var title = ""

    override fun setup(args: Bundle): Boolean {
        viewModel = ViewModelProvider(requireActivity())[SongListPageViewModel::class.java]
        playback = ViewModelProvider(requireActivity())[PlaybackViewModel::class.java]
        when {
            args.getString(Constants.MEDIA_BY_GENRE) != null -> {
                viewModel.title = Constants.MEDIA_BY_GENRE
                viewModel.genre = args.getParcelable(Constants.GENRE_OBJECT) ?: return false
                title = viewModel.genre.genre.orEmpty()
            }
            args.getString(Constants.MEDIA_BY_ARTIST) != null -> {
                viewModel.title = Constants.MEDIA_BY_ARTIST
                viewModel.artist = args.getParcelable(Constants.ARTIST_OBJECT) ?: return false
                title = getString(R.string.song_list_page_top, viewModel.artist.name)
            }
            args.getString(Constants.MEDIA_BY_GENRES) != null -> {
                viewModel.title = Constants.MEDIA_BY_GENRES
                viewModel.filters = args.getStringArrayList("filters_list") ?: arrayListOf()
                viewModel.filterNames = args.getStringArrayList("filter_name_list") ?: arrayListOf()
                title = viewModel.filtersTitle
            }
            args.getString(Constants.MEDIA_BY_YEAR) != null -> {
                viewModel.title = Constants.MEDIA_BY_YEAR
                viewModel.year = args.getInt("year_object")
                title = getString(R.string.song_list_page_year, viewModel.year)
            }
            args.getString(Constants.MEDIA_RANDOM) != null -> {
                viewModel.title = Constants.MEDIA_RANDOM
                title = getString(R.string.library_title_random)
            }
            args.getString(Constants.MEDIA_STARRED) != null -> {
                viewModel.title = Constants.MEDIA_STARRED
                title = getString(R.string.song_list_page_starred)
            }
            else -> return false
        }
        return true
    }

    override fun onStart() {
        super.onStart()
        MediaManager.registerPlaybackObserver(browserFuture, playback)
    }

    @Composable
    override fun Screen() {
        var live by remember { mutableStateOf<LiveData<List<Child>>>(viewModel.songList) }
        val songs by live.observeAsState(emptyList())
        val playingId by playback.currentSongId.observeAsState()
        var filter by rememberSaveable { mutableStateOf("") }
        var sort by rememberSaveable { mutableStateOf(CatalogueSort.ORIGINAL) }
        val all = songs.orEmpty()
        val shown = remember(all, filter, sort) { CatalogueSort.filter(CatalogueSort.songs(all, sort), filter) { it.title } }
        val random = viewModel.title == Constants.MEDIA_RANDOM
        val sortable = viewModel.title in setOf(Constants.MEDIA_BY_ARTIST, Constants.MEDIA_BY_GENRES, Constants.MEDIA_STARRED)
        val sorts = if (sortable) listOf(
            SortOption(CatalogueSort.ORIGINAL, R.string.sort_default),
            SortOption(Constants.MEDIA_BY_TITLE, R.string.menu_sort_name),
            SortOption(Constants.MEDIA_MOST_RECENTLY_STARRED, R.string.menu_sort_most_recently_starred),
            SortOption(Constants.MEDIA_LEAST_RECENTLY_STARRED, R.string.menu_sort_least_recently_starred),
        ) else emptyList()
        CatalogueScaffold(title, filter, { filter = it }, sort, sorts, { sort = it }, ::back, loading = false, empty = false,
            extra = {
                Text(countText(all.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 4.dp))
                if (random) {
                    IconButton(onClick = { viewModel.refreshRandom() }) {
                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.random_another_batch))
                    }
                }
                IconButton(onClick = { start(shown.shuffled().take(MAX_QUEUE), 0, title) }, enabled = shown.isNotEmpty()) {
                    Icon(painterResource(R.drawable.ic_shuffle), contentDescription = stringResource(R.string.player_shuffle),
                        tint = MaterialTheme.colorScheme.primary)
                }
                FilledIconButton(onClick = { start(shown.take(MAX_QUEUE), 0, title) }, enabled = shown.isNotEmpty(), modifier = Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = stringResource(R.string.player_play))
                }
            }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = dimensionResource(R.dimen.global_padding_bottom))) {
                itemsIndexed(shown, key = { i, s -> "${s.id}-$i" }) { i, song ->
                    SongRow(song, song.id == playingId,
                        onClick = { start(MusicUtil.limitPlayableMedia(shown, i), MusicUtil.getPlayableMediaPosition(shown, i)) },
                        onOptions = {
                            activity.navController.navigate(R.id.songBottomSheetDialog, Bundle().apply {
                                putParcelable(Constants.TRACK_OBJECT, song)
                                putInt(Constants.ITEM_POSITION, i)
                            })
                        })
                    // Por género se pide la página siguiente al llegar al final.
                    if (i == shown.lastIndex && viewModel.title == Constants.MEDIA_BY_GENRE && filter.isEmpty()) {
                        androidx.compose.runtime.LaunchedEffect(all.size) { viewModel.getSongsByPage(viewLifecycleOwner) }
                    }
                }
            }
        }
    }

    private fun countText(n: Int): String {
        val limit = when (viewModel.title) {
            Constants.MEDIA_BY_GENRE -> viewModel.maxNumberByGenre
            Constants.MEDIA_BY_YEAR -> viewModel.maxNumberByYear
            Constants.MEDIA_RANDOM -> return getString(R.string.random_batch_subtitle, SongListPageViewModel.RANDOM_BATCH)
            else -> Int.MAX_VALUE
        }
        return if (n < limit) getString(R.string.generic_list_page_count, n) else getString(R.string.generic_list_page_count_unknown, limit)
    }

    private companion object {
        const val MAX_QUEUE = 500
    }
}

/** Favoritos (R3): canciones, álbumes y artistas; reproducir, aleatorio y descargar las canciones favoritas. */
@UnstableApi
class FavoritesFragment : ComposePageFragment() {
    private var songs by mutableStateOf<List<Child>?>(null)
    private var sync by mutableStateOf(Preferences.isStarredSyncEnabled())

    override fun setup(args: Bundle): Boolean = true

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        // Sin argumentos: no se vuelve atrás.
        if (arguments == null) arguments = Bundle()
        return super.onCreateView(inflater, container, savedInstanceState)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Sin valor inicial vacío: el recuento queda en blanco hasta que responde el servidor.
        SongRepository().getStarredSongsOrEmpty().observe(viewLifecycleOwner) { list: List<Child>? ->
            if (list == null) return@observe
            songs = list
            // Con la descarga activada se bajan también las marcadas desde otro sitio, una vez por sesión.
            if (list.isNotEmpty() && sync && !sweptThisSession) {
                sweptThisSession = true
                downloadMissing(list)
            }
        }
    }

    @Composable
    override fun Screen() {
        val list = songs
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::back) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.content_description_back))
                }
                Text(stringResource(R.string.library_title_favorites), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).padding(start = 8.dp))
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(list?.let { getString(R.string.generic_list_page_count, it.size) } ?: "", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                IconButton(onClick = { play(true) }, enabled = !list.isNullOrEmpty()) {
                    Icon(painterResource(R.drawable.ic_shuffle), contentDescription = stringResource(R.string.player_shuffle),
                        tint = MaterialTheme.colorScheme.primary)
                }
                FilledIconButton(onClick = { play(false) }, enabled = !list.isNullOrEmpty(), modifier = Modifier.size(56.dp)) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = stringResource(R.string.player_play), modifier = Modifier.size(28.dp))
                }
            }
            Section(R.drawable.ic_favorite, R.string.favorites_songs) {
                activity.navController.navigate(R.id.songListPageFragment, Bundle().apply { putString(Constants.MEDIA_STARRED, Constants.MEDIA_STARRED) })
            }
            Section(R.drawable.ic_albums, R.string.favorites_albums) {
                activity.navController.navigate(R.id.albumListPageFragment, Bundle().apply { putString(Constants.ALBUM_STARRED, Constants.ALBUM_STARRED) })
            }
            Section(R.drawable.ic_artists, R.string.favorites_artists) {
                activity.navController.navigate(R.id.artistListPageFragment, Bundle().apply { putString(Constants.ARTIST_STARRED, Constants.ARTIST_STARRED) })
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .toggleable(value = sync, role = Role.Switch) { changeSync(it) }
                .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_download), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f).padding(start = 20.dp, end = 16.dp)) {
                    Text(stringResource(R.string.favorites_download_title), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.favorites_download_summary), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = sync, onCheckedChange = null)
            }
        }
    }

    @Composable
    private fun Section(icon: Int, label: Int, onClick: () -> Unit) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 20.dp))
        }
    }

    private fun changeSync(on: Boolean) {
        sync = on
        Preferences.setStarredSyncEnabled(on)
        if (on) songs?.let(::downloadMissing)
    }

    private fun play(shuffle: Boolean) {
        val list = songs.orEmpty()
        if (list.isEmpty()) return
        start(if (shuffle) list.shuffled() else list, 0, getString(R.string.library_title_favorites))
    }

    /** Descarga las favoritas que faltan. La comprobación va fuera del hilo principal. */
    private fun downloadMissing(list: List<Child>) {
        if (list.isEmpty()) return
        val app = context?.applicationContext ?: return
        val snapshot = ArrayList(list)
        val main = Handler(Looper.getMainLooper())
        SWEEP.execute {
            if (Preferences.getDownloadDirectoryUri() == null) {
                val manager = DownloadUtil.getDownloadTracker(app)
                val missing = snapshot.filterNot { manager.isDownloaded(it.id) }
                main.post {
                    missing.forEach { manager.download(MappingUtil.mapDownload(it), Download(it)) }
                    notifyStarted(app, missing.size)
                }
            } else {
                val missing = snapshot.filter { !ExternalAudioWriter.isPending(it.id) && ExternalAudioReader.getUri(it) == null }
                main.post {
                    missing.forEach { ExternalAudioWriter.downloadToUserDirectory(app, it) }
                    notifyStarted(app, missing.size)
                }
            }
        }
    }

    private companion object {
        var sweptThisSession = false
        val SWEEP = Executors.newSingleThreadExecutor()

        fun notifyStarted(context: Context, count: Int) {
            if (count <= 0) return
            Toast.makeText(context, context.resources.getQuantityString(R.plurals.songs_download_started, count, count), Toast.LENGTH_SHORT).show()
        }
    }
}
