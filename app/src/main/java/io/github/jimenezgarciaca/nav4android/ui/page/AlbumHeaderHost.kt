package io.github.jimenezgarciaca.nav4android.ui.page

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumInfo
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import io.github.jimenezgarciaca.nav4android.util.MusicUtil

/** Lo que la cabecera del álbum pide a AlbumPageFragment. */
interface AlbumHeaderActions {
    fun onPlay()
    fun onShuffle()
    fun onFavorite()
    fun onDownload()
    fun onArtist()
    fun onYear(year: Int)
}

/** Cabecera del álbum (R3, esquema A): carátula, artista, datos, notas y acciones. */
@Composable
fun AlbumHeader(a: AlbumID3, albumInfo: AlbumInfo?, tracks: List<Child>?, actions: AlbumHeaderActions) {
    // El estado del favorito cambia en el acto al pulsar; el registro lo confirma o lo
    // corrige cuando el álbum se vuelve a publicar.
    var favorite by remember(a) {
        mutableStateOf(FavoriteRegistry.resolve(FavoriteRegistry.Kind.ALBUM, a.id, a.starred != null))
    }
    val context = LocalContext.current
    val year = a.year
    val details = buildAnnotatedString {
        append(context.getString(R.string.page_kind_album))
        if (year > 0) {
            append(" · ")
            withLink(
                LinkAnnotation.Clickable(
                    tag = "year",
                    styles = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)),
                ) { actions.onYear(year) },
            ) { append(year.toString()) }
        }
        if (!a.genre.isNullOrEmpty()) {
            append(" · ")
            append(a.genre.orEmpty())
        }
        val count = a.songCount ?: tracks?.size ?: 0
        if (count > 0) {
            append(" · ")
            append(context.resources.getQuantityString(R.plurals.page_tracks_count, count, count))
        }
        val duration = a.duration ?: 0
        if (duration > 0) {
            append(" · ")
            append(MusicUtil.getReadableDurationString(duration.toLong(), false))
        }
    }
    PageHeader(
        cover = { m -> CoverArt(a.coverArtId, m, size = 600) },
        title = a.name.orEmpty(),
        subtitle = a.artist,
        onSubtitle = actions::onArtist,
        details = details,
        notes = albumInfo?.notes?.let { MusicUtil.forceReadableString(it) },
        canPlay = !tracks.isNullOrEmpty(),
        favorite = favorite,
        onFavorite = {
            favorite = !favorite
            actions.onFavorite()
        },
        onDownload = actions::onDownload,
        onShuffle = actions::onShuffle,
        onPlay = actions::onPlay,
    )
}
