package io.github.jimenezgarciaca.nav4android.viewmodel

import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistPageViewModelTest {

    private fun album(songCount: Int, releaseTypes: List<String?>?) = AlbumID3().apply {
        this.songCount = songCount
        @Suppress("UNCHECKED_CAST")
        this.releaseTypes = releaseTypes as List<String>?
    }

    @Test
    fun sectionType_usesTheReportedReleaseType() {
        assertEquals("ep", ArtistPageViewModel.sectionType(album(10, listOf("EP"))))
        assertEquals("live", ArtistPageViewModel.sectionType(album(1, listOf("Live", "Album"))))
    }

    // gonic manda [""] en vez de omitir el campo: sin comprobar el vacío, la clave del grupo sería "".
    @Test
    fun sectionType_fallsBackToTheSongCountWhenTheReleaseTypeIsBlank() {
        assertEquals("album", ArtistPageViewModel.sectionType(album(10, listOf(""))))
        assertEquals("single", ArtistPageViewModel.sectionType(album(2, listOf("   "))))
    }

    @Test
    fun sectionType_fallsBackToTheSongCountWithNoReleaseTypeAtAll() {
        assertEquals("album", ArtistPageViewModel.sectionType(album(8, null)))
        assertEquals("ep", ArtistPageViewModel.sectionType(album(3, emptyList())))
        assertEquals("single", ArtistPageViewModel.sectionType(album(2, listOf(null))))
    }
}
