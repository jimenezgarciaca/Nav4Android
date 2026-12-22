package io.github.jimenezgarciaca.nav4android.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioCoverArtDownloaderTest {

    @Test
    fun safeIdsKeepTheirName() {
        assertEquals("local_0f8fad5b-d9cb-469f-a165-70867728950e",
            RadioCoverArtDownloader.coverFileName("local_0f8fad5b-d9cb-469f-a165-70867728950e"))
        assertEquals("ra-42", RadioCoverArtDownloader.coverFileName("ra-42"))
    }

    @Test
    fun pathLikeIdsBecomeAHash() {
        for (id in listOf("../shared_prefs/x.xml", "..", "a/b", "a\\b", "x.y", "", null)) {
            val name = RadioCoverArtDownloader.coverFileName(id)
            assertTrue(name, name.matches(Regex("h_[0-9a-f]{64}")))
            assertFalse(name, name.contains("/") || name.contains(".."))
        }
    }

    @Test
    fun hashIsStable() {
        assertEquals(RadioCoverArtDownloader.coverFileName("../x"), RadioCoverArtDownloader.coverFileName("../x"))
    }
}
