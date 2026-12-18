package io.github.jimenezgarciaca.nav4android.repository

import io.github.jimenezgarciaca.nav4android.util.Constants.SeedType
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

    private fun lead(top: List<Song>, candidates: List<Song>, exclude: Set<String> = emptySet(), random: Random = Random(1)) =
        SimilarRadio.pickLeadGeneric(top, candidates, { it.id }, { it.artist }, "A", exclude, random)

    @Test
    fun artistRadioStartsWithOneOfTheArtistTopSongs() {
        val top = (1..8).map { Song("t$it", "A") }
        val candidates = listOf(Song("c1", "A"), Song("c2", "B"))
        repeat(20) { n ->
            val picked = lead(top, candidates, random = Random(n))!!
            assertTrue("${picked.id} no está entre las ${SimilarRadio.LEAD_FROM_TOP} primeras",
                picked.id in top.take(SimilarRadio.LEAD_FROM_TOP).map { it.id })
        }
    }

    @Test
    fun leadPrefersTheArtistOwnTopSongsAndSkipsExcluded() {
        val top = listOf(Song("x", "Z"), Song("t1", "A"), Song("t2", "A"))
        repeat(10) { n ->
            assertEquals("t2", lead(top, emptyList(), exclude = setOf("t1"), random = Random(n))!!.id)
        }
        // Si ninguna es suya por id (colaboraciones, otro identificador), vale cualquiera de la lista.
        assertEquals("x", lead(listOf(Song("x", "Z")), emptyList())!!.id)
    }

    @Test
    fun withoutTopSongsTheLeadIsOneOfTheArtistAmongSimilar() {
        val candidates = listOf(Song("c1", "B"), Song("c2", "A"), Song("c3", "C"))
        assertEquals("c2", lead(emptyList(), candidates)!!.id)
        assertNull(lead(emptyList(), listOf(Song("c1", "B"))))
    }

    // ── Radio por artistas similares ──

    @Test
    fun quotasFillTheBatchWithoutPassingTheCap() {
        repeat(20) { n ->
            val q = SimilarRadio.planQuotas(12, 23, SimilarRadio.PER_ARTIST_MAX, Random(n))
            assertEquals(23, q.sum())
            assertTrue(q.all { it <= SimilarRadio.PER_ARTIST_MAX })
        }
        // Con pocos similares no se pasa del tope: la tanda sale más corta.
        assertTrue(SimilarRadio.planQuotas(2, 23, 3, Random(1)).all { it == 3 })
        assertEquals(0, SimilarRadio.planQuotas(0, 23, 3).size)
    }

    @Test
    fun higherRankedArtistsGetMoreSongs() {
        val totals = IntArray(12)
        repeat(500) { n ->
            SimilarRadio.planQuotas(12, 23, SimilarRadio.PER_ARTIST_MAX, Random(n)).forEachIndexed { i, v -> totals[i] += v }
        }
        assertTrue("el primero (${totals[0]}) debe superar al último (${totals[11]})", totals[0] > 2 * totals[11])
        assertTrue(totals[2] > totals[9])
    }

    private fun artistOf(s: Song): String = s.artist

    @Test
    fun anchorGoesEveryFourSongsStartingWithIt() {
        val others = listOf("B", "C", "D", "E", "F", "G").flatMap { a -> (1..3).map { Song("$a$it", a) } }
        val anchor = (1..8).map { Song("a$it", "A") }
        val result = SimilarRadio.composeGeneric(others, anchor, true, null, ::artistOf, Random(3))
        result.forEachIndexed { i, song ->
            assertEquals("posición $i", i % SimilarRadio.ANCHOR_EVERY == 0, song.artist == "A")
        }
        assertEquals(others.size + result.count { it.artist == "A" }, result.size)
    }

    @Test
    fun followingBatchesPutTheAnchorFourthAndAvoidThePreviousArtist() {
        val others = listOf("B", "C", "D", "E").flatMap { a -> (1..3).map { Song("$a$it", a) } }
        val anchor = (1..5).map { Song("a$it", "A") }
        repeat(20) { n ->
            val result = SimilarRadio.composeGeneric(others, anchor, false, "B", ::artistOf, Random(n))
            assertTrue(result.first().artist != "B")
            assertEquals("A", result[3].artist)
            assertTrue(result.indices.filter { result[it].artist == "A" }.all { (it - 3) % SimilarRadio.ANCHOR_EVERY == 0 })
            for (i in 1 until result.size) {
                assertTrue("dos seguidas de ${result[i].artist}", result[i].artist != result[i - 1].artist)
            }
        }
    }

    @Test
    fun withoutOthersTheBatchIsOnlyTheAnchor() {
        val anchor = listOf(Song("a1", "A"), Song("a2", "A"))
        assertEquals(anchor, SimilarRadio.composeGeneric(emptyList(), anchor, true, null, ::artistOf))
    }

    @Test
    fun spreadSeparatesSongsOfTheSameArtist() {
        val songs = (1..3).map { Song("b$it", "B") } + (1..3).map { Song("c$it", "C") } + (1..3).map { Song("d$it", "D") }
        repeat(30) { n ->
            val result = SimilarRadio.spreadGeneric(songs, ::artistOf, null, Random(n))
            assertEquals(songs.toSet(), result.toSet())
            for (i in 1 until result.size) assertTrue(result[i].artist != result[i - 1].artist)
        }
    }

    @Test
    fun variousArtistsIsNotAnArtist() {
        assertTrue(SimilarRadio.isVariousArtists("Various Artists"))
        assertTrue(SimilarRadio.isVariousArtists("Varios Artistas"))
        assertTrue(SimilarRadio.isVariousArtists("V.A."))
        assertFalse(SimilarRadio.isVariousArtists("Fito & Fitipaldis"))
        assertFalse(SimilarRadio.isVariousArtists(null))
    }

    @Test
    fun seedRoundTrip() {
        val seed = SimilarRadio.Seed(SeedType.TRACK, "id-1", null, "Título | con separadores")
        assertEquals(seed, SimilarRadio.Seed.decode(seed.encode()))
        assertNull(SimilarRadio.Seed.decode(null))
        assertNull(SimilarRadio.Seed.decode("basura"))
    }
}
