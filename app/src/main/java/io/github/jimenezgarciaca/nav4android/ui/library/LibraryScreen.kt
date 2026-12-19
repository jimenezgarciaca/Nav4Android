package io.github.jimenezgarciaca.nav4android.ui.library

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.ui.components.IconTile
import io.github.jimenezgarciaca.nav4android.ui.components.PlayButton
import io.github.jimenezgarciaca.nav4android.util.MusicUtil

interface LibraryActions {
    fun openAlbums()
    fun openArtists()
    fun openGenres()
    fun openFavorites()
    fun playFavorites()
    fun openDownloads()
    fun playDownloads()
    fun openAllPlaylists()
    fun openPlaylist(playlist: Playlist)
    fun playPlaylist(playlist: Playlist)
    fun playlistOptions(playlist: Playlist)
}

/**
 * Biblioteca (R3, propuesta A): índice de secciones y, debajo, las listas. Favoritos, Descargas y
 * cada lista llevan un botón que las hace sonar; el resto de la fila abre la página.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(playlists: List<Playlist>?, refreshing: Boolean, onRefresh: () -> Unit, actions: LibraryActions) {
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(rememberNestedScrollInteropConnection()),
            contentPadding = PaddingValues(top = 4.dp, bottom = dimensionResource(R.dimen.global_padding_bottom)),
        ) {
            item { SectionRow(R.drawable.ic_albums, stringResource(R.string.library_title_album), actions::openAlbums) }
            item { SectionRow(R.drawable.ic_artists, stringResource(R.string.library_title_artist), actions::openArtists) }
            item { SectionRow(R.drawable.ic_genres, stringResource(R.string.library_title_genre), actions::openGenres) }
            item {
                SectionRow(
                    R.drawable.ic_favorite, stringResource(R.string.library_title_favorites), actions::openFavorites,
                    onPlay = actions::playFavorites,
                    tileColor = MaterialTheme.colorScheme.primaryContainer,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            item {
                SectionRow(
                    R.drawable.ic_download, stringResource(R.string.menu_download_label), actions::openDownloads,
                    onPlay = actions::playDownloads,
                    tileColor = MaterialTheme.colorScheme.tertiaryContainer,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            if (!playlists.isNullOrEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 20.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.library_your_playlists), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        TextButton(onClick = actions::openAllPlaylists) { Text(stringResource(R.string.home_see_all)) }
                    }
                }
                items(playlists, key = { it.id }) { playlist -> PlaylistRow(playlist, actions) }
            }
        }
    }
}

@Composable
private fun SectionRow(
    @DrawableRes icon: Int,
    title: String,
    onOpen: () -> Unit,
    onPlay: (() -> Unit)? = null,
    tileColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).combinedClickableOpen(onOpen).padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, tileColor, tint, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)), 22.dp)
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(horizontal = 16.dp))
        if (onPlay != null) {
            PlayButton(title, onPlay, diameter = 36.dp)
        } else {
            Icon(painterResource(R.drawable.ic_navigate_next), contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistRow(playlist: Playlist, actions: LibraryActions) {
    val name = playlist.name.orEmpty()
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = { actions.openPlaylist(playlist) }, onLongClick = { actions.playlistOptions(playlist) })
            .padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverArt(playlist.coverArtId, Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)), size = 150,
            placeholderRes = R.drawable.ic_playlist, iconSize = 22.dp)
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.playlist_counted_tracks, playlist.songCount,
                    MusicUtil.getReadableDurationString(playlist.duration, false)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        PlayButton(name, { actions.playPlaylist(playlist) }, diameter = 36.dp)
        IconButton(onClick = { actions.playlistOptions(playlist) }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_options_item, name))
        }
        Spacer(Modifier.width(0.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableOpen(onClick: () -> Unit): Modifier = this.then(Modifier.combinedClickable(onClick = onClick))
