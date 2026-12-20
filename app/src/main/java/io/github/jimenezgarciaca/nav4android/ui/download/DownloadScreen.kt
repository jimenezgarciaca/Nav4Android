package io.github.jimenezgarciaca.nav4android.ui.download

import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.viewmodel.DownloadState

interface DownloadActions {
    fun onGroup(group: DownloadGroup)
    fun onOpen(entry: DownloadEntry)
    fun onEntryOptions(entry: DownloadEntry)
    fun onBack()
    fun onPlay(shuffle: Boolean)
    fun onPlaySong(songs: List<Child>, index: Int)
    fun onSongOptions(song: Child, index: Int)
    fun onRefresh()
    fun onPickFolder()
}

@Composable
fun DownloadScreen(state: DownloadState, actions: DownloadActions) {
    val bottom = dimensionResource(R.dimen.global_padding_bottom)
    when {
        !state.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        state.total == 0 -> Empty(actions)
        else -> LazyColumn(
            Modifier.fillMaxSize().nestedScroll(rememberNestedScrollInteropConnection()),
            contentPadding = PaddingValues(bottom = bottom),
        ) {
            item { Header(state, actions) }
            val open = state.path.lastOrNull()
            if (open == null) item { Groups(state.group, actions) }
            if (state.entries.isNotEmpty()) {
                items(state.entries, key = { it.kind.name + it.key }) { EntryRow(it, actions) }
            } else {
                itemsIndexed(state.tracks, key = { _, s -> s.id }) { i, song -> SongRow(song, state.tracks, i, actions) }
            }
        }
    }
}

@Composable
private fun Header(state: DownloadState, actions: DownloadActions) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val open = state.path.lastOrNull()
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = if (open != null) 4.dp else 16.dp, end = 4.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (open != null) {
                IconButton(onClick = actions::onBack) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.content_description_back))
                }
            }
            Text(open?.title?.ifEmpty { null } ?: stringResource(R.string.download_title_section),
                style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            if (open == null) {
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_more_options))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.download_refresh_menu)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_refresh), contentDescription = null) },
                            onClick = { menu = false; actions.onRefresh() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.download_directory_set)) },
                            onClick = { menu = false; actions.onPickFolder() })
                    }
                }
            }
        }
        val count = state.tracks.size
        val parts = listOfNotNull(
            open?.subtitle,
            pluralStringResource(R.plurals.page_tracks_count, count, count),
            MusicUtil.getReadableDurationString(state.durationSeconds, false).takeIf { state.durationSeconds > 0 },
            Formatter.formatShortFileSize(context, state.bytes).takeIf { state.bytes > 0 },
        )
        Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp))
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { actions.onPlay(true) }) {
                Icon(painterResource(R.drawable.ic_shuffle), contentDescription = stringResource(R.string.download_shuffle_all_subtitle),
                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            }
            FilledIconButton(onClick = { actions.onPlay(false) }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_play), contentDescription = stringResource(R.string.download_play_all),
                    modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun Groups(current: DownloadGroup, actions: DownloadActions) {
    val labels = listOf(
        DownloadGroup.TRACKS to R.string.search_title_song,
        DownloadGroup.ALBUMS to R.string.search_title_album,
        DownloadGroup.ARTISTS to R.string.search_title_artist,
        DownloadGroup.PLAYLISTS to R.string.download_group_playlists,
    )
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(labels) { (g, res) -> FilterChip(selected = g == current, onClick = { actions.onGroup(g) }, label = { Text(stringResource(res)) }) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(entry: DownloadEntry, actions: DownloadActions) {
    val count = entry.songs.size
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .combinedClickable(onClick = { actions.onOpen(entry) }, onLongClick = { actions.onEntryOptions(entry) })
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val artist = entry.kind == DownloadGroup.ARTISTS
        CoverArt(entry.coverArtId, Modifier.size(52.dp).clip(if (artist) CircleShape else RoundedCornerShape(6.dp)), size = 150,
            placeholderRes = when (entry.kind) {
                DownloadGroup.ARTISTS -> R.drawable.ic_placeholder_artist
                DownloadGroup.PLAYLISTS -> R.drawable.ic_placeholder_playlist
                else -> R.drawable.ic_placeholder_album
            }, iconSize = 22.dp)
        Column(Modifier.weight(1f)) {
            Text(entry.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(entry.subtitle, pluralStringResource(R.plurals.page_tracks_count, count, count)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { actions.onEntryOptions(entry) }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_options_item, entry.title))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRow(song: Child, all: List<Child>, index: Int, actions: DownloadActions) {
    val title = song.title.orEmpty()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .combinedClickable(onClick = { actions.onPlaySong(all, index) }, onLongClick = { actions.onSongOptions(song, index) })
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverArt(song.coverArtId, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)), size = 150,
            placeholderRes = R.drawable.ic_placeholder_song, iconSize = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(song.artist, song.album).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(MusicUtil.getReadableDurationString((song.duration ?: 0).toLong(), false), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = { actions.onSongOptions(song, index) }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_options_item, title))
        }
    }
}

@Composable
private fun Empty(actions: DownloadActions) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.download_info_empty_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.download_info_empty_subtitle), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        // Con descargas en una carpeta externa que aún no se ha leído, desde aquí se puede indicar.
        Box(Modifier.padding(top = 16.dp)) {
            androidx.compose.material3.TextButton(onClick = actions::onPickFolder) { Text(stringResource(R.string.download_directory_set)) }
        }
    }
}
