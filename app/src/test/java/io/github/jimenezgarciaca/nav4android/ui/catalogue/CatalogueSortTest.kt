package io.github.jimenezgarciaca.nav4android.ui.catalogue

import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.util.Constants
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Date

class CatalogueSortTest {
    private fun album(id: String, name: String?, artist: String? = null, year: Int = 0, created: Date? = null, plays: Long? = 0) =
        AlbumID3(id = id, name = name, artist = artist).apply { this.year = year; this.created = created; playCount = plays }

    @Test
    fun filterIgnoresAccentsAndCase() {
        val list = listOf(album("1", "Canción del Mar"), album("2", "Otro"), album("3", null))
        assertEquals(listOf("1"), CatalogueSort.filter(list, "cancion", AlbumID3::name).map { it.id })
        assertEquals(3, CatalogueSort.filter(list, "  ", AlbumID3::name).size)
    }

    @Test
    fun albumOrders() {
        val list = listOf(
            album("a", "beta", "Zeta", 2001, Date(10), 5),
            album("b", "Alfa", "zeta", 1999, Date(30), null),
            album("c", null, "Ana", 2005, null, 9),
        )
        assertEquals(listOf("c", "b", "a"), CatalogueSort.albums(list, Constants.ALBUM_ORDER_BY_NAME).map { it.id })
        assertEquals(listOf("c", "b", "a"), CatalogueSort.albums(list, Constants.ALBUM_ORDER_BY_ARTIST).map { it.id })
        assertEquals(listOf("b", "a", "c"), CatalogueSort.albums(list, Constants.ALBUM_ORDER_BY_YEAR).map { it.id })
        assertEquals(listOf("b", "a", "c"), CatalogueSort.albums(list, Constants.ALBUM_ORDER_BY_RECENTLY_ADDED).map { it.id })
        assertEquals(listOf("c", "a", "b"), CatalogueSort.albums(list, Constants.ALBUM_ORDER_BY_MOST_PLAYED).map { it.id })
        // Un valor guardado desconocido ordena por nombre.
        assertEquals(listOf("c", "b", "a"), CatalogueSort.albums(list, "ALGO_ANTIGUO").map { it.id })
    }

    @Test
    fun randomKeepsWhatWasShownAndAppendsNewPages() {
        val first = listOf(album("1", "x"), album("2", "y"))
        val shuffled = CatalogueSort.extendRandom(null, first)
        val more = first + listOf(album("3", "z"), album("4", "w"))
        val extended = CatalogueSort.extendRandom(shuffled, more)
        assertEquals(shuffled.map { it.id }, extended.take(2).map { it.id })
        assertEquals(setOf("3", "4"), extended.drop(2).map { it.id }.toSet())
    }

    @Test
    fun artistsByAlbumCount() {
        val list = listOf(ArtistID3(id = "1", name = "B", albumCount = 1), ArtistID3(id = "2", name = "a", albumCount = 7))
        assertEquals(listOf("2", "1"), CatalogueSort.artists(list, Constants.ARTIST_ORDER_BY_ALBUM_COUNT).map { it.id })
        assertEquals(listOf("2", "1"), CatalogueSort.artists(list, Constants.ARTIST_ORDER_BY_NAME).map { it.id })
    }
}
