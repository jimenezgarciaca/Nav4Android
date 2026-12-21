package io.github.jimenezgarciaca.nav4android.ui.catalogue

import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Genre
import io.github.jimenezgarciaca.nav4android.util.Constants
import java.text.Normalizer
import java.util.Date
import java.util.Locale

/** Orden y filtro de los catálogos de la biblioteca, sin interfaz, para poder probarlos. */
object CatalogueSort {
    /** Sin tildes y en minúsculas, como el filtro anterior. */
    @JvmStatic
    fun normalize(s: String?): String {
        if (s == null) return ""
        return Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase(Locale.getDefault()).trim()
    }

    @JvmStatic
    fun <T> filter(items: List<T>, query: String?, name: (T) -> String?): List<T> {
        val q = normalize(query)
        if (q.isEmpty()) return items
        return items.filter { normalize(name(it)).contains(q) }
    }

    private val byText: Comparator<String> = String.CASE_INSENSITIVE_ORDER

    /** [random] es el orden barajado que se conserva; se usa tal cual con "Aleatorio". */
    @JvmStatic
    fun albums(albums: List<AlbumID3>, order: String?, random: List<AlbumID3>? = null): List<AlbumID3> = when (order) {
        Constants.ALBUM_ORDER_BY_ARTIST -> albums.sortedWith(compareBy(byText) { a: AlbumID3 -> a.artist.orEmpty() }.thenBy { it.year })
        Constants.ALBUM_ORDER_BY_YEAR -> albums.sortedBy { it.year }
        Constants.ALBUM_ORDER_BY_RANDOM -> random ?: albums.shuffled()
        Constants.ALBUM_ORDER_BY_RECENTLY_ADDED -> albums.sortedByDescending { it.created ?: EPOCH }
        Constants.ALBUM_ORDER_BY_RECENTLY_PLAYED -> albums.sortedByDescending { it.played ?: EPOCH }
        Constants.ALBUM_ORDER_BY_MOST_PLAYED -> albums.sortedByDescending { it.playCount ?: 0L }
        Constants.ALBUM_ORDER_BY_MOST_RECENTLY_STARRED -> albums.sortedWith(compareBy(nullsLast(reverseOrder<Date>())) { a: AlbumID3 -> a.starred })
        Constants.ALBUM_ORDER_BY_LEAST_RECENTLY_STARRED -> albums.sortedWith(compareBy(nullsLast(naturalOrder<Date>())) { a: AlbumID3 -> a.starred })
        ORIGINAL -> albums
        else -> albums.sortedWith(compareBy(byText) { a: AlbumID3 -> a.name.orEmpty() })
    }

    @JvmStatic
    fun artists(artists: List<ArtistID3>, order: String?): List<ArtistID3> = when (order) {
        Constants.ARTIST_ORDER_BY_RANDOM -> artists.shuffled()
        Constants.ARTIST_ORDER_BY_ALBUM_COUNT -> artists.sortedByDescending { it.albumCount }
        else -> artists.sortedWith(compareBy(byText) { a: ArtistID3 -> a.name.orEmpty() })
    }

    /** Canciones: por título o por fecha de favorita; [ORIGINAL] deja el orden del servidor. */
    @JvmStatic
    fun songs(songs: List<Child>, order: String?): List<Child> = when (order) {
        Constants.MEDIA_BY_TITLE -> songs.sortedWith(compareBy(byText) { s: Child -> s.title.orEmpty() })
        Constants.MEDIA_MOST_RECENTLY_STARRED -> songs.sortedWith(compareBy(nullsLast(reverseOrder<Date>())) { s: Child -> s.starred })
        Constants.MEDIA_LEAST_RECENTLY_STARRED -> songs.sortedWith(compareBy(nullsLast(naturalOrder<Date>())) { s: Child -> s.starred })
        else -> songs
    }

    /** Orden tal como llega del servidor. */
    const val ORIGINAL = ""

    @JvmStatic
    fun genres(genres: List<Genre>, order: String?): List<Genre> = when (order) {
        Constants.GENRE_ORDER_BY_RANDOM -> genres.shuffled()
        else -> genres.sortedWith(compareBy(byText) { g: Genre -> g.genre.orEmpty() })
    }

    /**
     * Barajado estable al cargar por páginas: lo ya barajado no se mueve y lo nuevo va detrás,
     * barajado aparte. Si la lista se acorta o cambia de raíz, se baraja entera.
     */
    @JvmStatic
    fun extendRandom(previous: List<AlbumID3>?, source: List<AlbumID3>): List<AlbumID3> {
        if (previous == null || previous.size > source.size) return source.shuffled()
        val seen = previous.mapNotNullTo(HashSet()) { it.id }
        if (previous.any { it.id !in source.mapNotNullTo(HashSet()) { s -> s.id } }) return source.shuffled()
        return previous + source.filter { it.id !in seen }.shuffled()
    }

    private val EPOCH = Date(0)
}
