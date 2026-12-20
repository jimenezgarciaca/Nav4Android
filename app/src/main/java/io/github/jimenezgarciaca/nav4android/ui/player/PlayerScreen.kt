package io.github.jimenezgarciaca.nav4android.ui.player

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.util.MusicUtil

/** Lo que muestra el reproductor desplegado. */
data class PlayerUiState(
    val title: String = "",
    val subtitle: String = "",
    val isRadio: Boolean = false,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val favorite: Boolean = false,
    val hasMedia: Boolean = false,
    val sleepLabel: String? = null,
    val queueOpen: Boolean = false,
)

interface PlayerActions {
    fun playPause()
    fun previous()
    fun next()
    fun toggleShuffle()
    fun cycleRepeat()
    fun seekTo(ms: Long)
    fun toggleFavorite()
    fun openAlbum()
    fun openArtist()
    fun copyText(text: String)
    fun sleepTimer()
    fun openQueue()
    fun songRadio()
    fun addToPlaylist()
    fun download()
    fun rate()
    fun playbackSpeed()
    fun trackInfo()
}

/**
 * Reproductor desplegado (R3, propuesta A, estilo Spotify): carátula, título, artista y favorito,
 * barra de posición, controles; abajo solo temporizador y cola. El resto, en el menú ⋮.
 */
@Composable
fun PlayerScreen(state: PlayerUiState, actions: PlayerActions, cover: @Composable (Modifier) -> Unit) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (landscape) {
        Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            cover(Modifier.fillMaxHeight().aspectRatio(1f))
            Column(Modifier.weight(1f).padding(start = 24.dp)) { Controls(state, actions) }
        }
    } else {
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = 16.dp, bottom = 16.dp), contentAlignment = Alignment.Center) {
                cover(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f))
            }
            Controls(state, actions)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Controls(state: PlayerUiState, actions: PlayerActions) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(state.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.combinedClickable(role = Role.Button, enabled = state.hasMedia,
                    onClick = actions::openAlbum, onLongClick = { actions.copyText(state.title) }))
            Text(state.subtitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.combinedClickable(role = Role.Button, enabled = state.hasMedia,
                    onClick = actions::openArtist, onLongClick = { actions.copyText(state.subtitle) }))
        }
        if (!state.isRadio) {
            Box(Modifier.size(48.dp).combinedClickable(role = Role.Button, enabled = state.hasMedia,
                onClick = actions::toggleFavorite, onLongClick = actions::rate), contentAlignment = Alignment.Center) {
                Icon(painterResource(if (state.favorite) R.drawable.ic_favorite else R.drawable.ic_favorites_outlined),
                    contentDescription = stringResource(R.string.content_description_favorite),
                    tint = if (state.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box {
            IconButton(onClick = { menu = true }, enabled = state.hasMedia) {
                Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_more_options))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                fun item(text: Int, action: () -> Unit) = @Composable {
                    DropdownMenuItem(text = { Text(stringResource(text)) }, onClick = { menu = false; action() })
                }
                if (!state.isRadio) {
                    item(R.string.radio_song, actions::songRadio)()
                    item(R.string.player_overflow_menu_add_to_playlist, actions::addToPlaylist)()
                    item(R.string.song_bottom_sheet_download, actions::download)()
                    item(R.string.song_bottom_sheet_rate, actions::rate)()
                    item(R.string.player_menu_speed, actions::playbackSpeed)()
                }
                item(R.string.player_menu_info, actions::trackInfo)()
            }
        }
    }

    if (!state.isRadio) {
        var dragging by remember { mutableStateOf(false) }
        var dragValue by remember { mutableFloatStateOf(0f) }
        val duration = state.durationMs.coerceAtLeast(1)
        val shown = if (dragging) dragValue else (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
        Slider(
            value = shown,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { actions.seekTo((dragValue * duration).toLong()); dragging = false },
            enabled = state.durationMs > 0,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Row(Modifier.fillMaxWidth()) {
            val pos = if (dragging) (dragValue * duration).toLong() else state.positionMs
            Text(time(pos), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(time(state.durationMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        Spacer(Modifier.height(24.dp))
    }

    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        val accent = MaterialTheme.colorScheme.primary
        val idle = MaterialTheme.colorScheme.onSurfaceVariant
        if (!state.isRadio) {
            IconButton(onClick = actions::toggleShuffle) {
                Icon(painterResource(R.drawable.ic_shuffle), contentDescription = stringResource(R.string.player_shuffle),
                    tint = if (state.shuffle) accent else idle)
            }
            IconButton(onClick = actions::previous, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_skip_previous), contentDescription = stringResource(R.string.player_previous),
                    modifier = Modifier.size(36.dp))
            }
        } else Spacer(Modifier.size(48.dp))
        FilledIconButton(onClick = actions::playPause, modifier = Modifier.size(72.dp), enabled = state.hasMedia) {
            Icon(painterResource(if (state.playing) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = stringResource(if (state.playing) R.string.player_pause else R.string.player_play),
                modifier = Modifier.size(36.dp))
        }
        if (!state.isRadio) {
            IconButton(onClick = actions::next, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_skip_next), contentDescription = stringResource(R.string.player_next),
                    modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = actions::cycleRepeat) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_repeat), contentDescription = stringResource(R.string.player_repeat),
                        tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) accent else idle)
                    if (state.repeatMode == Player.REPEAT_MODE_ONE) {
                        Text("1", style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else Spacer(Modifier.size(48.dp))
    }

    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        val accent = MaterialTheme.colorScheme.primary
        IconButton(onClick = actions::sleepTimer) {
            Icon(painterResource(R.drawable.ic_timer), contentDescription = stringResource(R.string.player_sleep_timer),
                tint = if (state.sleepLabel != null) accent else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.sleepLabel?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = accent) }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = actions::openQueue) {
            Icon(painterResource(R.drawable.ic_queue), contentDescription = stringResource(R.string.player_open_queue),
                tint = if (state.queueOpen) accent else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun time(ms: Long): String = MusicUtil.getReadableDurationString(ms.coerceAtLeast(0), true)
