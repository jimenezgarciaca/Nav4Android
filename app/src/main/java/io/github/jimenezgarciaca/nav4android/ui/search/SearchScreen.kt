package io.github.jimenezgarciaca.nav4android.ui.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.ui.components.PlayButton
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.viewmodel.SearchFilter
import io.github.jimenezgarciaca.nav4android.viewmodel.SearchResults
import io.github.jimenezgarciaca.nav4android.viewmodel.SearchViewModel
import kotlinx.coroutines.flow.filter

interface SearchActions {
    fun onQueryChange(text: String)
    fun onSubmit()
    fun onRecent(search: String)
    fun onDeleteRecent(search: String)
    fun onFilter(filter: SearchFilter)
    fun openArtist(artist: ArtistID3)
    fun playArtist(artist: ArtistID3)
    fun artistOptions(artist: ArtistID3)
    fun openAlbum(album: AlbumID3)
    fun playAlbum(album: AlbumID3)
    fun albumOptions(album: AlbumID3)
    /** Suena la pista [index] de [songs], con las demás detrás. */
    fun playSong(songs: List<Child>, index: Int)
    fun songOptions(song: Child, index: Int)
}

data class SearchState(
    val query: String,
    val filter: SearchFilter,
    val results: SearchResults?,
    val loading: Boolean,
    val recent: List<String>,
    val playingId: String?,
    val focusOnStart: Boolean,
)

@Composable
fun SearchScreen(state: SearchState, actions: SearchActions) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) { if (state.focusOnStart) runCatching { focusRequester.requestFocus() } }
    // Al desplazar los resultados se esconde el teclado.
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.filter { it }.collect {
            keyboard?.hide()
            focusManager.clearFocus()
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TextField(
            value = state.query,
            onValueChange = actions::onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                .focusRequester(focusRequester),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { actions.onQueryChange(""); runCatching { focusRequester.requestFocus() } }) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.search_clear))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                actions.onSubmit()
                keyboard?.hide()
            }),
        )
        Box(Modifier.fillMaxWidth().heightIn(min = 4.dp)) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 32.dp))
        }

        val results = state.results
        val bottom = dimensionResource(R.dimen.global_padding_bottom)
        when {
            results == null -> RecentList(state.recent, actions, listState, bottom)
            results.failed -> Message(stringResource(R.string.search_error))
            results.isEmpty -> Message(stringResource(R.string.search_title_empty_response))
            else -> Results(results, state, actions, listState, bottom)
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
}

@Composable
private fun RecentList(recent: List<String>, actions: SearchActions, listState: androidx.compose.foundation.lazy.LazyListState,
                       bottom: androidx.compose.ui.unit.Dp) {
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = bottom)) {
        if (recent.isNotEmpty()) item { SectionTitle(stringResource(R.string.search_recent)) }
        items(recent, key = { it }) { search ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).combinedClickableSimple { actions.onRecent(search) }
                    .padding(start = 20.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(painterResource(R.drawable.ic_history), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp))
                Text(search, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                IconButton(onClick = { actions.onDeleteRecent(search) }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.search_delete_recent, search),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun Results(results: SearchResults, state: SearchState, actions: SearchActions,
                    listState: androidx.compose.foundation.lazy.LazyListState, bottom: androidx.compose.ui.unit.Dp) {
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = bottom)) {
        item { Filters(state.filter, actions) }
        when (state.filter) {
            SearchFilter.ALL -> {
                results.best?.let { best -> item { BestCard(best, actions) } }
                if (results.songs.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.search_title_song), seeAll = results.songs.size > SearchViewModel.SONGS_IN_ALL) { actions.onFilter(SearchFilter.SONGS) } }
                    val shown = results.songs.take(SearchViewModel.SONGS_IN_ALL)
                    itemsIndexed(shown) { i, song -> SongRow(song, results.songs, i, state.playingId, actions) }
                }
                if (results.albums.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.search_title_album), seeAll = true) { actions.onFilter(SearchFilter.ALBUMS) } }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(results.albums, key = { it.id.orEmpty() }) { AlbumCard(it, actions) }
                        }
                    }
                }
                if (results.artists.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.search_title_artist), seeAll = true) { actions.onFilter(SearchFilter.ARTISTS) } }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(results.artists, key = { it.id.orEmpty() }) { ArtistCircle(it, actions) }
                        }
                    }
                }
            }
            SearchFilter.SONGS -> itemsIndexed(results.songs) { i, song -> SongRow(song, results.songs, i, state.playingId, actions) }
            SearchFilter.ALBUMS -> items(results.albums, key = { it.id.orEmpty() }) { AlbumRow(it, actions) }
            SearchFilter.ARTISTS -> items(results.artists, key = { it.id.orEmpty() }) { ArtistRow(it, actions) }
        }
    }
}

@Composable
private fun Filters(current: SearchFilter, actions: SearchActions) {
    val labels = listOf(
        SearchFilter.ALL to R.string.search_filter_all,
        SearchFilter.ARTISTS to R.string.search_title_artist,
        SearchFilter.ALBUMS to R.string.search_title_album,
        SearchFilter.SONGS to R.string.search_title_song,
    )
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(labels) { (f, res) ->
            FilterChip(selected = f == current, onClick = { actions.onFilter(f) }, label = { Text(stringResource(res)) })
        }
    }
}

@Composable
private fun SectionTitle(text: String, seeAll: Boolean = false, onSeeAll: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (seeAll) TextButton(onClick = onSeeAll) { Text(stringResource(R.string.search_see_all)) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BestCard(best: BestMatch, actions: SearchActions) {
    val (title, kind, cover, circle) = when (best) {
        is BestMatch.Artist -> Quad(best.artist.name.orEmpty(), stringResource(R.string.search_kind_artist), best.artist.coverArtId, true)
        is BestMatch.Album -> Quad(best.album.name.orEmpty(),
            listOfNotNull(stringResource(R.string.page_kind_album), best.album.artist).joinToString(" · "), best.album.coverArtId, false)
    }
    val open = { when (best) { is BestMatch.Artist -> actions.openArtist(best.artist); is BestMatch.Album -> actions.openAlbum(best.album) } }
    val options = { when (best) { is BestMatch.Artist -> actions.artistOptions(best.artist); is BestMatch.Album -> actions.albumOptions(best.album) } }
    val play = { when (best) { is BestMatch.Artist -> actions.playArtist(best.artist); is BestMatch.Album -> actions.playAlbum(best.album) } }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = open, onLongClick = options).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CoverArt(cover, Modifier.size(88.dp).clip(if (circle) CircleShape else RoundedCornerShape(8.dp)), size = 300,
                placeholderRes = if (circle) R.drawable.ic_placeholder_artist else R.drawable.ic_placeholder_album, iconSize = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(kind, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            PlayButton(title, play, diameter = 48.dp)
        }
    }
}

private data class Quad(val a: String, val b: String, val c: String?, val d: Boolean)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRow(song: Child, all: List<Child>, index: Int, playingId: String?, actions: SearchActions) {
    val title = song.title.orEmpty()
    val playing = song.id == playingId
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .combinedClickable(onClick = { actions.playSong(all, index) }, onLongClick = { actions.songOptions(song, index) })
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverArt(song.coverArtId, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)), size = 150,
            placeholderRes = R.drawable.ic_placeholder_song, iconSize = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(listOfNotNull(song.artist, song.album).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(MusicUtil.getReadableDurationString(song.duration?.toLong() ?: 0L, false), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = { actions.songOptions(song, index) }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_options_item, title))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCard(album: AlbumID3, actions: SearchActions) {
    Column(Modifier.width(140.dp).clip(RoundedCornerShape(8.dp))
        .combinedClickable(onClick = { actions.openAlbum(album) }, onLongClick = { actions.albumOptions(album) })) {
        Box(Modifier.size(140.dp)) {
            CoverArt(album.coverArtId, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)))
            PlayButton(album.name.orEmpty(), { actions.playAlbum(album) }, Modifier.align(Alignment.BottomEnd).padding(8.dp))
        }
        Text(album.name.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp))
        Text(album.artist.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistCircle(artist: ArtistID3, actions: SearchActions) {
    Column(Modifier.width(104.dp).clip(RoundedCornerShape(8.dp))
        .combinedClickable(onClick = { actions.openArtist(artist) }, onLongClick = { actions.artistOptions(artist) }),
        horizontalAlignment = Alignment.CenterHorizontally) {
        CoverArt(artist.coverArtId, Modifier.size(104.dp).clip(CircleShape), size = 300, placeholderRes = R.drawable.ic_placeholder_artist, iconSize = 36.dp)
        Text(artist.name.orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumRow(album: AlbumID3, actions: SearchActions) {
    val name = album.name.orEmpty()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .combinedClickable(onClick = { actions.openAlbum(album) }, onLongClick = { actions.albumOptions(album) })
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverArt(album.coverArtId, Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)), size = 150)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(album.artist, album.year?.takeIf { it > 0 }?.toString()).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        PlayButton(name, { actions.playAlbum(album) }, diameter = 36.dp)
        IconButton(onClick = { actions.albumOptions(album) }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_options_item, name))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistRow(artist: ArtistID3, actions: SearchActions) {
    val name = artist.name.orEmpty()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .combinedClickable(onClick = { actions.openArtist(artist) }, onLongClick = { actions.artistOptions(artist) })
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverArt(artist.coverArtId, Modifier.size(52.dp).clip(CircleShape), size = 150, placeholderRes = R.drawable.ic_placeholder_artist, iconSize = 22.dp)
        Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        PlayButton(name, { actions.playArtist(artist) }, diameter = 36.dp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableSimple(onClick: () -> Unit): Modifier = this.then(Modifier.combinedClickable(onClick = onClick))
