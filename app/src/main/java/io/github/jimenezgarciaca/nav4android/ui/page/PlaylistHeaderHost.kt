package io.github.jimenezgarciaca.nav4android.ui.page

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.util.MusicUtil

interface PlaylistHeaderActions {
    fun onPlay()
    fun onShuffle()
    fun onDownload()
}

/** Cabecera de una lista (R3, esquema A): mosaico si no tiene carátula, datos con descargadas, acciones. */
@Composable
fun PlaylistHeader(playlist: Playlist, tracks: List<Child>?, downloaded: List<Download>?, actions: PlaylistHeaderActions) {
    val context = LocalContext.current
    // Mosaico de cuatro carátulas al azar si la lista no tiene carátula propia, como antes.
    val mosaic = remember(tracks) { tracks.orEmpty().mapNotNull { it.coverArtId }.distinct().shuffled().take(4) }
    val downloadedCount = remember(tracks, downloaded) {
        val done = downloaded.orEmpty().filter { it.downloadState == 1 }.mapTo(HashSet()) { it.id }
        tracks.orEmpty().count { it.id in done }
    }
    val count = tracks?.size ?: playlist.songCount
    val details = buildString {
        append(context.getString(R.string.page_kind_playlist))
        if (count > 0) append(" · ").append(context.resources.getQuantityString(R.plurals.page_tracks_count, count, count))
        val duration = tracks?.sumOf { (it.duration ?: 0).toLong() } ?: playlist.duration
        if (duration > 0) append(" · ").append(MusicUtil.getReadableDurationString(duration, false))
        if (downloadedCount > 0) append(" · ").append(context.getString(R.string.playlist_page_downloaded_count, downloadedCount))
    }
    PageHeader(
        cover = { m ->
            if (!playlist.coverArtId.isNullOrBlank() || mosaic.size < 4) {
                CoverArt(playlist.coverArtId ?: mosaic.firstOrNull(), m, size = 600, placeholderRes = R.drawable.ic_playlist)
            } else {
                Column(m) {
                    for (row in 0..1) {
                        Row(Modifier.weight(1f)) {
                            for (col in 0..1) {
                                Box(Modifier.weight(1f).fillMaxSize()) {
                                    CoverArt(mosaic[row * 2 + col], Modifier.fillMaxSize(), size = 300)
                                }
                            }
                        }
                    }
                }
            }
        },
        title = playlist.name.orEmpty(),
        subtitle = null,
        onSubtitle = null,
        details = AnnotatedString(details),
        notes = playlist.comment,
        canPlay = !tracks.isNullOrEmpty(),
        favorite = null,
        onFavorite = null,
        onDownload = actions::onDownload,
        onShuffle = actions::onShuffle,
        onPlay = actions::onPlay,
    )
}
