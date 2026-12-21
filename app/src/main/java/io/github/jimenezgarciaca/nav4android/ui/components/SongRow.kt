package io.github.jimenezgarciaca.nav4android.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.util.MusicUtil

/** Fila de canción común (R3): carátula, título, artista y álbum, duración y ⋮. La que suena, en color. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    song: Child,
    playing: Boolean,
    onClick: () -> Unit,
    onOptions: () -> Unit,
    subtitle: String? = null,
    /** Si no es null, se muestra el número de pista en lugar de la carátula (páginas de álbum). */
    trackNumber: String? = null,
    downloaded: Boolean = false,
) {
    val title = song.title.orEmpty()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .combinedClickable(onClick = onClick, onLongClick = onOptions)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (trackNumber != null) {
            Text(trackNumber, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(32.dp))
        } else {
            CoverArt(song.coverArtId, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)), size = 150,
                placeholderRes = R.drawable.ic_placeholder_song, iconSize = 20.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(subtitle ?: listOfNotNull(song.artist, song.album).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (downloaded) {
            Icon(painterResource(R.drawable.ic_aa_downloaded), contentDescription = stringResource(R.string.page_downloaded_icon),
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        }
        Text(MusicUtil.getReadableDurationString((song.duration ?: 0).toLong(), false), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = onOptions) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_options_item, title))
        }
    }
}
