package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.os.Bundle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.SimilarRadio
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.PlaybackShortcuts
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.ui.components.PlayButton
import io.github.jimenezgarciaca.nav4android.ui.components.SongRow
import io.github.jimenezgarciaca.nav4android.ui.page.ArtistActions
import io.github.jimenezgarciaca.nav4android.ui.page.ArtistActionsRow
import io.github.jimenezgarciaca.nav4android.ui.page.PageScaffold
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.util.UIUtil
import io.github.jimenezgarciaca.nav4android.viewmodel.ArtistPageViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaybackViewModel
import kotlinx.coroutines.delay

/**
 * Página de artista entera en Compose (R3, esquema A): imagen y nombre, acciones, populares (5),
 * secciones de álbumes, «Aparece en», similares y biografía al final.
 */
@UnstableApi
class ArtistPageFragment : ComposePageFragment(), ArtistActions {
    private lateinit var viewModel: ArtistPageViewModel
    private lateinit var playback: PlaybackViewModel
    private lateinit var artist: ArtistID3

    override fun setup(args: Bundle): Boolean {
        artist = args.getParcelable(Constants.ARTIST_OBJECT) ?: return false
        viewModel = ViewModelProvider(requireActivity())[ArtistPageViewModel::class.java]
        playback = ViewModelProvider(requireActivity())[PlaybackViewModel::class.java]
        viewModel.setArtist(artist)
        viewModel.fetchCategorizedAlbums(viewLifecycleOwner)
        return true
    }

    override fun onStart() {
        super.onStart()
        MediaManager.registerPlaybackObserver(browserFuture, playback)
    }

    @Composable
    override fun Screen() {
        val current = viewModel.artist ?: artist
        val info by remember { viewModel.getArtistInfo(current.id) }.observeAsState()
        val top by viewModel.artistTopSongList.observeAsState()
        val sections by viewModel.mapOfAlbums.observeAsState()
        val appearsOn by viewModel.appearsOn.observeAsState()
        val playingId by playback.currentSongId.observeAsState()
        val context = LocalContext.current
        // Sin populares a los tres segundos, se avisa en vez de dejar el hueco de carga.
        var topTimedOut by remember { mutableStateOf(false) }
        LaunchedEffect(top) {
            topTimedOut = false
            if (top.isNullOrEmpty()) { delay(TOP_SONGS_TIMEOUT); topTimedOut = true }
        }
        val topSongs = top.orEmpty()
        PageScaffold(current.name.orEmpty(), ::back, emptyList()) {
            item("hero") { Hero(current) }
            item("actions") {
                ArtistActionsRow(FavoriteRegistry.resolve(FavoriteRegistry.Kind.ARTIST, current.id, current.starred != null), this@ArtistPageFragment)
            }
            item("top-title") {
                SectionTitle(stringResource(R.string.artist_page_title_most_streamed_song_section),
                    if (topSongs.size > TOP_SONGS_SHOWN) ::openAllTopSongs else null)
            }
            if (topSongs.isEmpty() && topTimedOut) {
                item("top-empty") {
                    Text(stringResource(R.string.artist_page_title_most_streamed_song_unavailable), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
            itemsIndexed(topSongs.take(TOP_SONGS_SHOWN), key = { i, s -> "top-${s.id}-$i" }) { i, song ->
                SongRow(song, song.id == playingId,
                    onClick = { start(MusicUtil.limitPlayableMedia(topSongs, i), MusicUtil.getPlayableMediaPosition(topSongs, i)) },
                    onOptions = { songOptions(song, i) },
                    subtitle = song.album)
            }
            sections.orEmpty().forEach { (type, albums) ->
                if (albums.isNotEmpty()) albumSection("sec-$type", sectionTitle(context, type), albums)
            }
            appearsOn?.takeIf { it.isNotEmpty() }?.let { albumSection("appears", context.getString(R.string.artist_page_title_appears_on_section), it, showArtist = true) }
            info?.similarArtists?.takeIf { it.isNotEmpty() }?.let { similar ->
                item("similar-title") { SectionTitle(stringResource(R.string.artist_page_title_album_more_like_this_button), null) }
                item("similar") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(similar, key = { it.id.orEmpty() }) { ArtistCircle(it) }
                    }
                }
            }
            val bio = info?.biography?.let { MusicUtil.forceReadableString(it).trim() }.orEmpty()
            val lastFm = info?.lastFmUrl
            if (bio.isNotEmpty() || lastFm != null) {
                item("bio") { Biography(bio, lastFm) }
            }
        }
    }

    private fun LazyListScope.albumSection(key: String, title: String, albums: List<AlbumID3>, showArtist: Boolean = false) {
        item("$key-title") { SectionTitle(title, if (albums.size > 5) ({ openAlbumList(title, albums) }) else null) }
        item(key) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(albums, key = { it.id.orEmpty() }) { AlbumCard(it, showArtist) }
            }
        }
    }

    @Composable
    private fun Hero(a: ArtistID3) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.6f)) {
            // Imagen del artista; si no tiene carátula propia, la del servidor por su id.
            CoverArt(a.coverArtId?.takeIf { it.isNotBlank() } ?: a.id, Modifier.fillMaxSize(), size = 800,
                placeholderRes = R.drawable.ic_placeholder_artist, iconSize = 64.dp)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)))))
            Text(a.name.orEmpty(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = Color.White,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(16.dp))
        }
    }

    @Composable
    private fun SectionTitle(text: String, onSeeAll: (() -> Unit)?) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (onSeeAll != null) TextButton(onClick = onSeeAll) { Text(stringResource(R.string.artist_page_title_most_streamed_song_see_all_button)) }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun AlbumCard(album: AlbumID3, showArtist: Boolean) {
        Column(Modifier.width(140.dp).clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = { openAlbum(album) }, onLongClick = { albumOptions(album) })) {
            Box(Modifier.size(140.dp)) {
                CoverArt(album.coverArtId, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)))
                PlayButton(album.name.orEmpty(), { PlaybackShortcuts.playAlbum(activity, browserFuture, album) },
                    Modifier.align(Alignment.BottomEnd).padding(8.dp))
            }
            Text(album.name.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp))
            val sub = if (showArtist) album.artist else album.year.takeIf { it > 0 }?.toString()
            if (!sub.isNullOrEmpty()) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun ArtistCircle(a: ArtistID3) {
        Column(Modifier.width(104.dp).clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = { openArtist(a) }, onLongClick = { artistOptions(a) }),
            horizontalAlignment = Alignment.CenterHorizontally) {
            CoverArt(a.coverArtId?.takeIf { it.isNotBlank() } ?: a.id, Modifier.size(104.dp).clip(CircleShape), size = 300,
                placeholderRes = R.drawable.ic_placeholder_artist, iconSize = 36.dp)
            Text(a.name.orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        }
    }

    @Composable
    private fun Biography(bio: String, lastFm: String?) {
        var expanded by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp)) {
            Text(stringResource(R.string.artist_page_title_biography_section), style = MaterialTheme.typography.titleLarge)
            if (bio.isNotEmpty()) {
                Text(bio, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp).clickable { expanded = !expanded })
            }
            if (lastFm != null) {
                TextButton(onClick = { UIUtil.openServerLink(requireContext(), lastFm) }, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.artist_page_title_biography_more_button))
                }
            }
        }
    }

    private fun sectionTitle(context: android.content.Context, type: String): String = context.getString(when (type) {
        "ep" -> R.string.artist_page_title_ep_section
        "single" -> R.string.artist_page_title_single_section
        "compilation" -> R.string.artist_page_title_compilation_section
        "soundtrack" -> R.string.artist_page_title_soundtrack_section
        "live" -> R.string.artist_page_title_live_section
        "remix" -> R.string.artist_page_title_remix_section
        else -> R.string.artist_page_title_album_section
    })

    // --- Acciones ---

    private fun artistBundle(a: ArtistID3) = Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, a.strippedForNav()) }
    private fun albumBundle(a: AlbumID3) = Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, a.strippedForNav()) }
    private fun openAlbum(a: AlbumID3) = activity.navController.navigate(R.id.albumPageFragment, albumBundle(a))
    private fun albumOptions(a: AlbumID3) = activity.navController.navigate(R.id.albumBottomSheetDialog, albumBundle(a))
    private fun openArtist(a: ArtistID3) = activity.navController.navigate(R.id.artistPageFragment, artistBundle(a))
    private fun artistOptions(a: ArtistID3) = activity.navController.navigate(R.id.artistBottomSheetDialog, artistBundle(a))

    private fun songOptions(song: Child, index: Int) {
        activity.navController.navigate(R.id.songBottomSheetDialog, Bundle().apply {
            putParcelable(Constants.TRACK_OBJECT, song)
            putInt(Constants.ITEM_POSITION, index)
        })
    }

    private fun openAllTopSongs() {
        activity.navController.navigate(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_BY_ARTIST, Constants.MEDIA_BY_ARTIST)
            putParcelable(Constants.ARTIST_OBJECT, (viewModel.artist ?: artist).strippedForNav())
        })
    }

    private fun openAlbumList(title: String, albums: List<AlbumID3>) {
        activity.navController.navigate(R.id.albumListPageFragment, Bundle().apply {
            putString(Constants.ALBUM_LIST_TITLE, title)
            putParcelableArrayList(Constants.ALBUMS_OBJECT, ArrayList(albums.map { it.strippedForNav() }))
        })
    }

    override fun onFavorite() = viewModel.setFavorite()
    override fun onMore() = artistOptions(viewModel.artist ?: artist)

    override fun onRadio() {
        val a = viewModel.artist ?: artist
        MediaManager.startSimilarRadio(browserFuture, SimilarRadio.Seed.of(Constants.SeedType.ARTIST, a.id, a.id, a.name), null, null)
        activity.setBottomSheetInPeek(true)
    }

    override fun onShuffle() {
        val live = viewModel.artistShuffleList
        live.observe(viewLifecycleOwner, object : androidx.lifecycle.Observer<List<Child>?> {
            override fun onChanged(value: List<Child>?) {
                if (value.isNullOrEmpty()) return
                live.removeObserver(this)
                start(value, 0, (viewModel.artist ?: artist).name)
            }
        })
    }

    /** Las populares, en su orden; sin populares, todas al azar. */
    override fun onPlay() {
        val top = viewModel.artistTopSongList.value
        if (top.isNullOrEmpty()) onShuffle() else start(top, 0, (viewModel.artist ?: artist).name)
    }

    private companion object {
        const val TOP_SONGS_SHOWN = 5
        const val TOP_SONGS_TIMEOUT = 3000L
    }
}
