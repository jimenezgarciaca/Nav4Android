package io.github.jimenezgarciaca.nav4android.ui.search

import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BestMatchPickerTest {
    private fun artist(id: String, name: String) = ArtistID3(id = id, name = name)
    private fun album(id: String, name: String) = AlbumID3(id = id, name = name)

    @Test
    fun exactArtistWins() {
        val r = BestMatchPicker.pick("los faros", listOf(artist("1", "Faro Sur"), artist("2", "Los Faros")), listOf(album("a", "Los Faros")))
        assertEquals("2", (r as BestMatch.Artist).artist.id)
    }

    @Test
    fun exactAlbumBeatsFirstArtist() {
        val r = BestMatchPicker.pick("Brújula", listOf(artist("1", "Brujo")), listOf(album("a", "Otro"), album("b", "brujula")))
        assertEquals("b", (r as BestMatch.Album).album.id)
    }

    @Test
    fun fallsBackToFirstArtistThenAlbum() {
        assertEquals("1", (BestMatchPicker.pick("x", listOf(artist("1", "A")), listOf(album("a", "B"))) as BestMatch.Artist).artist.id)
        assertEquals("a", (BestMatchPicker.pick("x", emptyList(), listOf(album("a", "B"))) as BestMatch.Album).album.id)
    }

    @Test
    fun nothingWhenEmptyOrWithoutIds() {
        assertNull(BestMatchPicker.pick("x", null, null))
        assertNull(BestMatchPicker.pick("", listOf(ArtistID3(id = null, name = "")), emptyList()))
    }
}
