package io.github.jimenezgarciaca.nav4android.ui.download

import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.util.Constants
import java.text.Collator

/** Formas de agrupar las descargas (R3, propuesta A). Género y año se quitaron el 20 dic 2026. */
enum class DownloadGroup(val preference: String) {
    TRACKS(Constants.DOWNLOAD_TYPE_TRACK),
    ALBUMS(Constants.DOWNLOAD_TYPE_ALBUM),
    ARTISTS(Constants.DOWNLOAD_TYPE_ARTIST),
    PLAYLISTS(Constants.DOWNLOAD_TYPE_PLAYLIST);

    companion object {
        /** Un valor guardado que ya no existe (género, año) o vacío vuelve a Pistas. */
        @JvmStatic
        fun fromPreference(value: String?): DownloadGroup = entries.firstOrNull { it.preference == value } ?: TRACKS
    }
}

/** Una fila de grupo: álbum, artista o lista, con sus canciones descargadas. */
data class DownloadEntry(
    val kind: DownloadGroup,
    val key: String,
    val title: String,
    val subtitle: String?,
    val coverArtId: String?,
    val songs: List<Child>,
)

object DownloadGrouping {
    /** Pistas sin repetir, en el orden de la base de datos (artista del álbum, álbum, disco, pista). */
    @JvmStatic
    fun tracks(songs: List<Child>): List<Child> = songs.distinctBy { it.id }

    @JvmStatic
    fun group(songs: List<Child>, by: DownloadGroup, playlistCovers: Map<String, String> = emptyMap()): List<DownloadEntry> {
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        val unique = tracks(songs)
        return when (by) {
            DownloadGroup.TRACKS -> emptyList()
            DownloadGroup.ALBUMS -> unique.groupBy { albumKey(it) }.map { (key, list) ->
                val first = list.first()
                DownloadEntry(by, key, first.album.orBlank(), albumArtistOrArtist(first), first.coverArtId, list)
            }.sortedWith(blankLast(collator) { e: DownloadEntry -> albumSortKey(e.songs.first()) }.thenBy(collator) { it.title })
            DownloadGroup.ARTISTS -> unique.groupBy { artistKey(it) }.map { (key, list) ->
                val first = list.first()
                DownloadEntry(by, key, artistName(first), null, first.coverArtId, list)
            }.sortedWith(blankLast(collator) { e: DownloadEntry -> e.title })
            DownloadGroup.PLAYLISTS -> songs.filterIsInstance<Download>().filter { !it.playlistId.isNullOrEmpty() }
                .groupBy { it.playlistId!! }.map { (key, list) ->
                    val first = list.first()
                    val tracks: List<Child> = list.distinctBy { it.id }
                    DownloadEntry(by, key, first.playlistName.orBlank(), null, playlistCovers[key] ?: first.coverArtId, tracks)
                }.sortedWith(compareBy(collator) { e: DownloadEntry -> e.title })
        }
    }

    /** Duración en segundos y tamaño en bytes de [songs]. */
    @JvmStatic
    fun totals(songs: List<Child>): Pair<Long, Long> =
        songs.sumOf { (it.duration ?: 0).toLong() } to songs.sumOf { it.size ?: 0L }

    // Como el orden de DownloadDao: artista del álbum y, si no hay, el nombre del álbum.
    internal fun albumSortKey(song: Child): String? =
        song.albumArtist?.trim()?.takeIf { it.isNotEmpty() } ?: song.album?.trim()?.takeIf { it.isNotEmpty() }

    /** Orden alfabético sin distinguir mayúsculas ni tildes; vacíos y nulos al final. */
    private fun <T> blankLast(collator: Collator, key: (T) -> String?): Comparator<T> = Comparator { a, b ->
        val x = key(a)?.takeIf { it.isNotBlank() }
        val y = key(b)?.takeIf { it.isNotBlank() }
        when {
            x == null && y == null -> 0
            x == null -> 1
            y == null -> -1
            else -> collator.compare(x, y)
        }
    }

    // Sin id de álbum (pasa en algunos servidores), el nombre; dos álbumes sin nada no se mezclan con otros.
    internal fun albumKey(song: Child): String = song.albumId?.takeIf { it.isNotEmpty() }
        ?: "name:${song.album.orEmpty()}|${albumArtistOrArtist(song).orEmpty()}"

    internal fun artistKey(song: Child): String = song.artistId?.takeIf { it.isNotEmpty() } ?: "name:${artistName(song)}"

    private fun artistName(song: Child): String = song.artist.orBlank()

    internal fun albumArtistOrArtist(song: Child): String? =
        song.albumArtist?.trim()?.takeIf { it.isNotEmpty() } ?: song.artist?.trim()?.takeIf { it.isNotEmpty() }

    private fun String?.orBlank(): String = this?.trim().orEmpty()
}
