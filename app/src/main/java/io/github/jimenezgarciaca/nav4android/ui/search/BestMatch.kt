package io.github.jimenezgarciaca.nav4android.ui.search

import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import java.text.Normalizer
import java.util.Locale

/** Resultado destacado de la búsqueda: un artista o un álbum. */
sealed interface BestMatch {
    data class Artist(val artist: ArtistID3) : BestMatch
    data class Album(val album: AlbumID3) : BestMatch
}

/**
 * El servidor devuelve listas por tipo, sin decir cuál encaja mejor. Orden: artista con el nombre
 * exacto; álbum con el nombre exacto; primer artista; primer álbum. Sin tildes ni mayúsculas.
 */
object BestMatchPicker {
    @JvmStatic
    fun pick(query: String?, artists: List<ArtistID3>?, albums: List<AlbumID3>?): BestMatch? {
        val q = normalize(query)
        val a = artists.orEmpty().filter { !it.id.isNullOrEmpty() }
        val b = albums.orEmpty().filter { !it.id.isNullOrEmpty() }
        if (q.isNotEmpty()) {
            a.firstOrNull { normalize(it.name) == q }?.let { return BestMatch.Artist(it) }
            b.firstOrNull { normalize(it.name) == q }?.let { return BestMatch.Album(it) }
        }
        a.firstOrNull()?.let { return BestMatch.Artist(it) }
        b.firstOrNull()?.let { return BestMatch.Album(it) }
        return null
    }

    internal fun normalize(s: String?): String {
        if (s.isNullOrBlank()) return ""
        val stripped = Normalizer.normalize(s.trim(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return stripped.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    }
}
