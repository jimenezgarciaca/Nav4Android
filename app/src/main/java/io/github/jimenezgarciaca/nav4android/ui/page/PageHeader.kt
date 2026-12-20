package io.github.jimenezgarciaca.nav4android.ui.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R

/**
 * Cabecera de las páginas de álbum y de lista (R3, esquema A): carátula, título, enlace al artista,
 * una línea de datos siempre visible y, debajo, favorito y descargar a la izquierda; aleatorio y el
 * botón grande de reproducir a la derecha. Lo demás sigue en el menú ⋮ de la barra superior.
 */
@Composable
fun PageHeader(
    cover: @Composable (Modifier) -> Unit,
    title: String,
    subtitle: String?,
    onSubtitle: (() -> Unit)?,
    details: AnnotatedString,
    notes: String?,
    canPlay: Boolean,
    favorite: Boolean?,
    onFavorite: (() -> Unit)?,
    onDownload: (() -> Unit)?,
    onShuffle: () -> Unit,
    onPlay: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            cover(Modifier.widthIn(max = 260.dp).fillMaxWidth(0.65f).aspectRatio(1f).clip(RoundedCornerShape(8.dp)))
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrEmpty()) {
                val m = if (onSubtitle != null) Modifier.clickable(onClick = onSubtitle) else Modifier
                Text(subtitle, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = m.padding(vertical = 4.dp))
            }
            if (details.isNotEmpty()) {
                Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            if (favorite != null && onFavorite != null) {
                IconButton(onClick = onFavorite) {
                    Icon(
                        painterResource(if (favorite) R.drawable.ic_favorite else R.drawable.ic_favorites_outlined),
                        contentDescription = stringResource(R.string.content_description_favorite),
                        tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (onDownload != null) {
                IconButton(onClick = onDownload, enabled = canPlay) {
                    Icon(painterResource(R.drawable.ic_download), contentDescription = stringResource(R.string.content_description_download_all))
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onShuffle, enabled = canPlay) {
                Icon(
                    painterResource(R.drawable.ic_shuffle),
                    contentDescription = stringResource(R.string.album_page_shuffle_button),
                    tint = if (canPlay) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp),
                )
            }
            FilledIconButton(onClick = onPlay, enabled = canPlay, modifier = Modifier.size(56.dp),
                colors = IconButtonDefaults.filledIconButtonColors()) {
                Icon(painterResource(R.drawable.ic_play), contentDescription = stringResource(R.string.album_page_play_button),
                    modifier = Modifier.size(28.dp))
            }
        }
        if (!notes.isNullOrBlank()) {
            var expanded by remember(notes) { mutableStateOf(false) }
            Text(
                notes,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
