package io.github.jimenezgarciaca.nav4android.ui.download

import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.util.Constants
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadGroupingTest {
    private fun song(id: String, album: String?, albumId: String?, artist: String?, artistId: String?,
                     playlist: String? = null, duration: Int? = 100, size: Long? = 1000) =
        Download(id).apply {
            this.album = album; this.albumId = albumId; this.artist = artist; this.artistId = artistId
            this.duration = duration; this.size = size
            if (playlist != null) { playlistId = playlist; playlistName = "Lista $playlist" }
        }

    private val songs = listOf(
        song("1", "Norte", "a1", "Marta Rey", "r1", "p1"),
        song("2", "Norte", "a1", "Marta Rey", "r1"),
        song("3", "Mar adentro", "a2", "Los Faros", "r2", "p1"),
        song("4", "Sin id", null, "Nadie", null, duration = null, size = null),
        song("1", "Norte", "a1", "Marta Rey", "r1", "p2"),
    )

    @Test
    fun oldPreferenceValuesFallBackToTracks() {
        assertEquals(DownloadGroup.TRACKS, DownloadGroup.fromPreference(Constants.DOWNLOAD_TYPE_GENRE))
        assertEquals(DownloadGroup.TRACKS, DownloadGroup.fromPreference(Constants.DOWNLOAD_TYPE_YEAR))
        assertEquals(DownloadGroup.TRACKS, DownloadGroup.fromPreference(null))
        assertEquals(DownloadGroup.TRACKS, DownloadGroup.fromPreference(""))
        assertEquals(DownloadGroup.ALBUMS, DownloadGroup.fromPreference(Constants.DOWNLOAD_TYPE_ALBUM))
    }

    @Test
    fun tracksAreUnique() {
        assertEquals(listOf("1", "2", "3", "4"), DownloadGrouping.tracks(songs).map { it.id })
    }

    @Test
    fun albumsKeepSongsWithoutAlbumIdAndSortByArtist() {
        val albums = DownloadGrouping.group(songs, DownloadGroup.ALBUMS)
        assertEquals(listOf("Mar adentro", "Norte", "Sin id"), albums.map { it.title })
        assertEquals(2, albums.first { it.title == "Norte" }.songs.size)
    }

    @Test
    fun artistsAndPlaylists() {
        assertEquals(listOf("Los Faros", "Marta Rey", "Nadie"), DownloadGrouping.group(songs, DownloadGroup.ARTISTS).map { it.title })
        val lists = DownloadGrouping.group(songs, DownloadGroup.PLAYLISTS, mapOf("p1" to "cover-p1"))
        assertEquals(listOf("Lista p1", "Lista p2"), lists.map { it.title })
        assertEquals("cover-p1", lists[0].coverArtId)
        assertEquals(listOf("1", "3"), lists[0].songs.map { it.id })
    }

    // Casos de la antigua DownloadHorizontalAdapterTest.
    private fun child(id: String, album: String, artist: String?, albumArtist: String? = null) = Child(id).apply {
        title = "Pista $id"; this.album = album; albumId = album; this.artist = artist; artistId = artist; this.albumArtist = albumArtist
    }

    @Test
    fun tracksKeepDatabaseOrder() {
        val list = listOf(child("z", "Shared", "A"), child("a", "Shared", "A"))
        assertEquals(listOf("z", "a"), DownloadGrouping.tracks(list).map { it.id })
    }

    @Test
    fun albumSortingPrioritizesAlbumArtistAndIsCaseInsensitive() {
        val list = listOf(
            child("3", "Charlie Album", "Artist C"),
            child("1", "Zeta Album", "Artist Z", "Alpha Artist"),
            child("2", "beta album", "Artist B", "bravo artist"),
        )
        assertEquals(listOf("Zeta Album", "beta album", "Charlie Album"),
            DownloadGrouping.group(list, DownloadGroup.ALBUMS).map { it.title })
    }

    @Test
    fun blankArtistNamesSortLast() {
        val list = listOf(child("b", "X", "  "), child("n", "Y", "Named"), child("m", "Z", null))
        assertEquals("Named", DownloadGrouping.group(list, DownloadGroup.ARTISTS).first().title)
    }

    @Test
    fun totalsIgnoreMissingValues() {
        assertEquals(300L to 3000L, DownloadGrouping.totals(DownloadGrouping.tracks(songs)))
    }
}
