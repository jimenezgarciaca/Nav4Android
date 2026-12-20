package io.github.jimenezgarciaca.nav4android.ui.catalogue

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Genre
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.ui.components.PlayButton
import io.github.jimenezgarciaca.nav4android.util.MusicUtil

private val GRID_MIN = 156.dp

@Composable
private fun bottomPadding() = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = dimensionResource(R.dimen.global_padding_bottom))

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumGrid(albums: List<AlbumID3>, open: (AlbumID3) -> Unit, play: (AlbumID3) -> Unit, options: (AlbumID3) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(GRID_MIN), Modifier.fillMaxSize(), contentPadding = bottomPadding(),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items(albums, key = { it.id.orEmpty() }) { album ->
            Column(Modifier.clip(RoundedCornerShape(8.dp)).combinedClickable(onClick = { open(album) }, onLongClick = { options(album) })) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    CoverArt(album.coverArtId, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)))
                    PlayButton(album.name.orEmpty(), { play(album) }, Modifier.align(Alignment.BottomEnd).padding(8.dp), diameter = 44.dp)
                }
                Text(album.name.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp))
                Text(album.artist.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArtistGrid(artists: List<ArtistID3>, open: (ArtistID3) -> Unit, options: (ArtistID3) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(GRID_MIN), Modifier.fillMaxSize(), contentPadding = bottomPadding(),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items(artists, key = { it.id.orEmpty() }) { artist ->
            Column(Modifier.clip(RoundedCornerShape(8.dp)).combinedClickable(onClick = { open(artist) }, onLongClick = { options(artist) }),
                horizontalAlignment = Alignment.CenterHorizontally) {
                CoverArt(artist.coverArtId, Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape),
                    placeholderRes = R.drawable.ic_placeholder_artist, iconSize = 40.dp)
                Text(artist.name.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                if (artist.albumCount > 0) {
                    Text(pluralStringResource(R.plurals.catalogue_album_count, artist.albumCount, artist.albumCount),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun GenreGrid(genres: List<Genre>, open: (Genre) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(GRID_MIN), Modifier.fillMaxSize(), contentPadding = bottomPadding(),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(genres, key = { it.genre.orEmpty() }) { genre ->
            Card(onClick = { open(genre) }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(16.dp)) {
                    Text(genre.genre.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (genre.albumCount > 0) {
                        Text(pluralStringResource(R.plurals.catalogue_album_count, genre.albumCount, genre.albumCount),
                            style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistList(playlists: List<Playlist>, open: (Playlist) -> Unit, play: (Playlist) -> Unit, options: (Playlist) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = dimensionResource(R.dimen.global_padding_bottom))) {
        items(playlists, key = { it.id }) { playlist ->
            val name = playlist.name.orEmpty()
            Row(
                Modifier.fillMaxWidth().combinedClickable(onClick = { open(playlist) }, onLongClick = { options(playlist) })
                    .padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CoverArt(playlist.coverArtId, Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)), size = 150,
                    placeholderRes = R.drawable.ic_placeholder_playlist, iconSize = 22.dp)
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.playlist_counted_tracks, playlist.songCount,
                        MusicUtil.getReadableDurationString(playlist.duration, false)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                PlayButton(name, { play(playlist) }, diameter = 36.dp)
                IconButton(onClick = { options(playlist) }) {
                    Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_options_item, name))
                }
            }
        }
    }
}
