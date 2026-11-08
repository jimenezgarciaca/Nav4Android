package com.eddyizm.tempus.repository

import com.eddyizm.tempus.util.Constants.SeedType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SimilarRadioTest {
    private data class Song(val id: String, val artist: String, val album: String = "x", val title: String = id)

    private fun select(
        candidates: List<Song>,
        seed: SimilarRadio.Seed,
        exclude: Set<String> = emptySet(),
        previous: String? = null,
        random: Random = Random(1)
    ) = SimilarRadio.selectGeneric(
        candidates, { it.id }, { it.artist }, { it.album },
        { SimilarRadio.titleKey(it.title, it.artist) },
        seed, exclude, previous, random
    )

    private val artistSeed = SimilarRadio.Seed(SeedType.ARTIST, "A", "A", "Artista A")

    @Test
    fun removesExcludedDuplicatesAndOtherEditions() {
        val candidates = listOf(
            Song("1", "B", title = "Canción"),
            Song("1", "B", title = "Canción"),
            Song("2", "B", title = "Canción (Remastered 2011)"),
            Song("3", "C", title = "Otra"),
            Song("seed", "D", title = "Semilla")
        )
        val result = select(candidates, artistSeed, exclude = setOf("seed"))
        assertEquals(2, result.size)
        assertTrue(result.any { it.artist == "C" })
        assertFalse(result.any { it.id == "seed" })
    }

    @Test
    fun limitsTheSeedArtistAndEveryOtherArtist() {
        val candidates = (1..30).map { Song("a$it", "A") } + (1..30).map { Song("b$it", "B") } +
            (1..30).map { Song("c$it", "C", title = "c$it") }
        val result = select(candidates, artistSeed)
        assertEquals(SimilarRadio.SEED_ARTIST_MAX, result.count { it.artist == "A" })
        assertEquals(SimilarRadio.OTHER_ARTIST_MAX, result.count { it.artist == "B" })
        assertEquals(SimilarRadio.OTHER_ARTIST_MAX, result.count { it.artist == "C" })
    }

    @Test
    fun avoidsTwoInARowFromTheSameArtistWhenPossible() {
        val artists = listOf("B", "C", "D", "E", "F", "G")
        val candidates = artists.flatMap { a -> (1..4).map { Song("$a$it", a) } }
        val result = select(candidates, artistSeed, previous = "B", random = Random(5))
        assertTrue(result.first().artist != "B")
        for (i in 1 until result.size) {
            assertTrue("dos seguidas de ${result[i].artist}", result[i].artist != result[i - 1].artist)
        }
    }

    @Test
    fun albumSeedDropsTheAlbumItself() {
        val seed = SimilarRadio.Seed(SeedType.ALBUM, "alb", "A", "Álbum")
        val candidates = listOf(Song("1", "A", album = "alb"), Song("2", "B", album = "otro"))
        assertEquals(listOf("2"), select(candidates, seed).map { it.id })
    }

    @Test
    fun seedRoundTrip() {
        val seed = SimilarRadio.Seed(SeedType.TRACK, "id-1", null, "Título | con separadores")
        assertEquals(seed, SimilarRadio.Seed.decode(seed.encode()))
        assertNull(SimilarRadio.Seed.decode(null))
        assertNull(SimilarRadio.Seed.decode("basura"))
    }
}
