package io.github.jimenezgarciaca.nav4android.repository

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.DiscTitle
import io.github.jimenezgarciaca.nav4android.subsonic.models.InternetRadioStation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class AutomotiveRepositoryTest {

    private fun station(name: String?) = InternetRadioStation(null, name, null, null, null, null)

    private fun names(stations: List<InternetRadioStation>) = stations.map { it.name }

    private fun mediaItemWithDisc(disc: Int): MediaItem = MediaItem.Builder()
        .setMediaId("track-$disc")
        .setMediaMetadata(MediaMetadata.Builder().setDiscNumber(disc).build())
        .build()

    @Test
    fun radiosAreSortedCaseInsensitively() {
        val result = AutomotiveRepository.sortRadioStations(listOf(station("zeta"), station("alpha"), station("Beta")))
        assertEquals(listOf("alpha", "Beta", "zeta"), names(result))
    }

    @Test
    fun nullStationNamesSortFirstWithoutCrashing() {
        val result = AutomotiveRepository.sortRadioStations(listOf(station("b"), station(null), station("a")))
        assertEquals(listOf(null, "a", "b"), names(result))
    }

    @Test
    fun multiDiscAlbumGroupsTracksByDiscNumber() {
        val context = mock(Context::class.java)
        `when`(context.getString(R.string.disc_titleless, "1")).thenReturn("Disc 1")
        `when`(context.getString(R.string.disc_titleless, "2")).thenReturn("Disc 2")

        val result = AutomotiveRepository.getMultiDiscTitles(context, ArrayList(), listOf(mediaItemWithDisc(1), mediaItemWithDisc(2)))

        assertEquals("Disc 1", result[1])
        assertEquals("Disc 2", result[2])
    }

    @Test
    fun singleDiscAlbumDoesNotGroupTracks() {
        val result = AutomotiveRepository.getMultiDiscTitles(mock(Context::class.java), ArrayList(),
            listOf(mediaItemWithDisc(1), mediaItemWithDisc(1)))
        assertTrue(result.isEmpty())
    }

    @Test
    fun multiDiscAlbumUsesDiscTitles() {
        val discTitles = listOf(DiscTitle(1, "Dawn to Dusk"), DiscTitle(2, "Twilight to Starlight"))
        val context = mock(Context::class.java)
        `when`(context.getString(R.string.disc_titlefull, "1", "Dawn to Dusk")).thenReturn("Disc 1 - Dawn to Dusk")
        `when`(context.getString(R.string.disc_titlefull, "2", "Twilight to Starlight")).thenReturn("Disc 2 - Twilight to Starlight")

        val result = AutomotiveRepository.getMultiDiscTitles(context, discTitles, listOf(mediaItemWithDisc(1), mediaItemWithDisc(2)))

        assertEquals("Disc 1 - Dawn to Dusk", result[1])
        assertEquals("Disc 2 - Twilight to Starlight", result[2])
    }

    @Test
    fun groupLetterIgnoresAccentsAndCase() {
        assertEquals("A", AutomotiveRepository.groupLetter("álvaro"))
        assertEquals("E", AutomotiveRepository.groupLetter("Extremoduro"))
        assertEquals("N", AutomotiveRepository.groupLetter("ñu"))
    }

    @Test
    fun groupLetterSendsNonLettersToHash() {
        assertEquals("#", AutomotiveRepository.groupLetter("2 Minutos"))
        assertEquals("#", AutomotiveRepository.groupLetter(""))
        assertEquals("#", AutomotiveRepository.groupLetter(null))
    }

    private fun album(artistId: String, artist: String, compilation: Boolean?) = AlbumID3().apply {
        this.artistId = artistId
        this.artist = artist
        this.isCompilation = compilation
    }

    @Test
    fun artistMixesTakeOneAlbumPerArtistWithoutCompilations() {
        val frequent = listOf(
            album("a1", "Fito", null),
            album("a1", "Fito", null),
            album("va", "Various Artists", null),
            album("c1", "Recopilatorio", true))
        val recent = listOf(
            album("a2", "Estopa", null),
            album("a3", "Pereza", false),
            album("a4", "Marea", null),
            album("a5", "Extremoduro", null))

        val picked = AutomotiveRepository.artistMixSources(frequent, recent)

        assertEquals(listOf("a1", "a2", "a3", "a4"), picked.map { it.artistId })
    }

    @Test
    fun artistMixesToleratesMissingLists() {
        assertTrue(AutomotiveRepository.artistMixSources(null, null).isEmpty())
    }
}
