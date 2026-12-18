package io.github.jimenezgarciaca.nav4android.repository

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.util.Constants.SeedType
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.random.Random

/**
 * Radio de música parecida desde una canción, un álbum o un artista.
 *
 * La radio sale del artista de partida (el de la canción, el del álbum o el propio artista):
 *
 * - Sus artistas similares son los [SIMILAR_ARTISTS] primeros que da el servidor (getArtistInfo2,
 *   ya limitados a la biblioteca). Cuanto más arriba en esa lista, más canciones le tocan; cada
 *   artista pone como mucho [PER_ARTIST_MAX] por tanda.
 *
 * - El artista de partida suena como mucho una de cada [ANCHOR_EVERY] canciones. Desde un
 *   artista, la radio empieza por una de sus [LEAD_FROM_TOP] canciones más escuchadas; desde una
 *   canción, por ella; desde un álbum, por un similar, y sin canciones de ese álbum.
 *
 * - Las canciones de cada artista salen de sus más escuchadas (getTopSongs) y, si no bastan, de
 *   sus álbumes, de uno en uno y al azar.
 *
 * - No se repite ninguna canción (ni otra edición de la misma) en toda la radio, y no suenan dos
 *   seguidas del mismo artista mientras haya alternativa.
 *
 * - Al quedar [EXTEND_WHEN_LEFT] canciones se pide otra tanda, siempre desde el mismo artista de
 *   partida, para que la radio no se aleje de lo que se eligió.
 *
 * Si no se conoce el artista de partida o el servidor no da similares, se usa el método anterior:
 * getSimilarSongs y getSimilarSongs2, que reparten al azar entre los similares.
 */
object SimilarRadio {
    private const val TAG = "SimilarRadio"

    const val BATCH = 30
    const val SIMILAR_ARTISTS = 12
    const val PER_ARTIST_MAX = 3
    const val ANCHOR_EVERY = 4
    const val EXTEND_WHEN_LEFT = 5
    const val LEAD_FROM_TOP = 5

    // Método anterior (sin artista de partida o sin similares).
    const val SEED_ARTIST_MAX = 10
    const val OTHER_ARTIST_MAX = 4
    private const val FETCH = 150
    private const val FETCH_TOP = 20

    private const val TOP_SONGS = 20
    private const val MAX_ALBUMS_PER_FILL = 3
    private const val FETCH_THREADS = 4

    /** Origen de la radio; se guarda en Preferences mientras la radio está activa. */
    data class Seed(val type: SeedType, val id: String, val artistId: String?, val title: String?) {
        fun encode(): String = listOf(type.name, id, artistId ?: "", title ?: "").joinToString(SEP)

        companion object {
            private const val SEP = "\u001F"

            /** Null si falta el id (así la llamada desde Java no falla con un modelo incompleto). */
            @JvmStatic
            fun of(type: SeedType, id: String?, artistId: String?, title: String?): Seed? =
                if (id.isNullOrEmpty()) null else Seed(type, id, artistId, title)

            @JvmStatic
            fun decode(value: String?): Seed? {
                if (value.isNullOrEmpty()) return null
                val parts = value.split(SEP, limit = 4)
                if (parts.size < 4) return null
                val type = runCatching { SeedType.valueOf(parts[0]) }.getOrNull() ?: return null
                if (parts[1].isEmpty()) return null
                return Seed(type, parts[1], parts[2].ifEmpty { null }, parts[3].ifEmpty { null })
            }
        }
    }

    fun interface Result {
        fun onSongs(songs: List<Child>)
    }

    // ─────────────────────────────────────────────────────────────
    // Estado de la radio en curso (solo se toca desde [worker])
    // ─────────────────────────────────────────────────────────────

    private class ArtistRef(val id: String, val name: String)

    private class Pool(var name: String?) {
        val top = ArrayList<Child>()
        val songs = ArrayList<Child>()
        val ids = HashSet<String>()
        var topFetched = false
        var albumIds: List<String>? = null
        val fetchedAlbums = HashSet<String>()

        fun add(song: Child) {
            val id = song.id ?: return
            if (ids.add(id)) songs.add(song)
        }
    }

    private class Session(val key: String) {
        var similar: List<ArtistRef>? = null
        val pools = HashMap<String, Pool>()
        val usedIds = HashSet<String>()
        val usedTitles = HashSet<String>()
    }

    private val worker: ExecutorService by lazy { Executors.newSingleThreadExecutor() }
    private val fetcher: ExecutorService by lazy { Executors.newFixedThreadPool(FETCH_THREADS) }
    private val main: Handler by lazy { Handler(Looper.getMainLooper()) }
    private var session: Session? = null

    /**
     * Primera tanda: empieza una radio nueva. Desde una canción, [seedSong] va delante. [exclude]
     * son ids que no deben repetirse (lo que ya suena). El resultado llega en el hilo principal.
     */
    @JvmStatic
    fun first(seed: Seed, seedSong: Child?, exclude: Set<String>, result: Result) {
        val anchor = anchorOf(seed)
        if (anchor == null) {
            legacyFirst(seed, seedSong, exclude, result)
            return
        }
        worker.execute {
            val s = Session(sessionKey(seed))
            session = s
            val songs = build(s, seed, anchor, seedSong, exclude, null, true)
            if (songs == null) main.post { legacyFirst(seed, seedSong, exclude, result) }
            else deliver(songs, result)
        }
    }

    /**
     * Tanda siguiente, otra vez desde la semilla. Si la radio en curso es otra, empieza una nueva
     * (la mezcla desde lo que suena y la reproducción continua llegan por aquí). [lastArtistId]
     * evita repetir artista en la unión.
     */
    @JvmStatic
    fun next(seed: Seed, exclude: Set<String>, lastArtistId: String?, result: Result) {
        val anchor = anchorOf(seed)
        if (anchor == null) {
            legacyNext(seed, exclude, lastArtistId, result)
            return
        }
        worker.execute {
            val key = sessionKey(seed)
            val s = session?.takeIf { it.key == key } ?: Session(key).also { session = it }
            val songs = build(s, seed, anchor, null, exclude, lastArtistId, false)
            if (songs == null) {
                val all = HashSet(exclude).apply { addAll(s.usedIds) }
                main.post { legacyNext(seed, all, lastArtistId, result) }
            } else {
                deliver(songs, result)
            }
        }
    }

    // Sin el título: Android Auto guarda la semilla con el nombre del artista ya resuelto.
    private fun sessionKey(seed: Seed): String = seed.type.name + ":" + seed.id

    private fun anchorOf(seed: Seed): String? =
        (if (seed.type == SeedType.ARTIST) seed.id else seed.artistId)?.takeIf { it.isNotBlank() }

    private fun deliver(songs: List<Child>, result: Result) {
        val playable = ArrayList(songs)
        MusicUtil.ratingFilter(playable)
        main.post { result.onSongs(playable) }
    }

    /**
     * Tanda de la radio por artistas similares. Null si el servidor no da similares (entonces se
     * usa el método anterior); lista vacía si ya no queda nada nuevo que poner.
     */
    private fun build(
        s: Session,
        seed: Seed,
        anchorId: String,
        seedSong: Child?,
        exclude: Set<String>,
        previousArtist: String?,
        first: Boolean
    ): List<Child>? = try {
        buildOrThrow(s, seed, anchorId, seedSong, exclude, previousArtist, first)
    } catch (e: Exception) {
        Log.e(TAG, "Radio por artistas similares falló", e)
        null
    }

    private fun buildOrThrow(
        s: Session,
        seed: Seed,
        anchorId: String,
        seedSong: Child?,
        exclude: Set<String>,
        previousArtist: String?,
        first: Boolean
    ): List<Child>? {
        val similar = s.similar ?: fetchSimilar(anchorId).also { s.similar = it }
        if (similar.isEmpty()) return null
        val random = Random.Default

        val blocked = HashSet(exclude)
        blocked.addAll(s.usedIds)
        if (seed.type == SeedType.TRACK) blocked.add(seed.id)
        val titles = HashSet(s.usedTitles)
        seedSong?.let { song ->
            song.id?.let { blocked.add(it) }
            titleKey(song.title, song.artist)?.let { titles.add(it) }
        }
        val skipAlbum = if (seed.type == SeedType.ALBUM) seed.id else null
        fun usable(song: Child): Boolean {
            val id = song.id ?: return false
            if (id in blocked) return false
            if (skipAlbum != null && song.albumId == skipAlbum) return false
            val key = titleKey(song.title, song.artist)
            return key == null || key !in titles
        }
        fun take(song: Child) {
            song.id?.let { blocked.add(it) }
            titleKey(song.title, song.artist)?.let { titles.add(it) }
        }

        val anchorSlots = BATCH / ANCHOR_EVERY - (if (seedSong != null) 1 else 0)
        val quotas = planQuotas(similar.size, BATCH - BATCH / ANCHOR_EVERY, PER_ARTIST_MAX, random)

        // Canciones de los artistas que entran en esta tanda (en paralelo).
        val anchorPool = s.pools.getOrPut(anchorId) { Pool(seed.title.takeIf { seed.type == SeedType.ARTIST }) }
        val wanted = ArrayList<Pair<String, Pool>>()
        wanted.add(anchorId to anchorPool)
        similar.forEachIndexed { i, a ->
            if (quotas[i] > 0) wanted.add(a.id to s.pools.getOrPut(a.id) { Pool(a.name) })
        }
        val need = HashMap<String, Int>().apply {
            put(anchorId, anchorSlots + (if (first && seed.type == SeedType.ARTIST) 1 else 0))
            similar.forEachIndexed { i, a -> if (quotas[i] > 0) put(a.id, quotas[i]) }
        }
        val tasks: List<Future<*>> = wanted.map { (id, pool) ->
            fetcher.submit(Runnable { fill(pool, id, need[id] ?: 1, ::usable) })
        }
        tasks.forEach { runCatching { it.get() }.onFailure { e -> Log.w(TAG, "Canciones de un artista", e) } }

        // Artista de partida.
        val anchorFirst = first && seed.type == SeedType.ARTIST
        val anchorSongs = ArrayList<Pair<Child, String>>()
        if (anchorFirst) {
            val lead = pickLeadGeneric(anchorPool.top.filter(::usable), anchorPool.songs.filter(::usable),
                { it.id }, { it.artistId }, anchorId, emptySet(), random)
            lead?.let { anchorSongs.add(it to anchorId); take(it) }
        }
        for (song in anchorPool.songs.filter(::usable).shuffled(random)) {
            if (anchorSongs.size >= anchorSlots + (if (anchorFirst) 1 else 0)) break
            if (!usable(song)) continue
            anchorSongs.add(song to anchorId)
            take(song)
        }

        // Similares, según el reparto; lo que un artista no pueda poner pasa a los siguientes.
        val others = ArrayList<Pair<Child, String>>()
        val given = IntArray(similar.size)
        similar.forEachIndexed { i, a ->
            val pool = s.pools[a.id] ?: return@forEachIndexed
            for (song in pool.songs.filter(::usable).shuffled(random)) {
                if (given[i] >= quotas[i]) break
                if (!usable(song)) continue
                others.add(song to a.id)
                take(song)
                given[i]++
            }
        }
        var missing = quotas.sum() - given.sum()
        while (missing > 0) {
            var progress = false
            for ((i, a) in similar.withIndex()) {
                if (missing == 0) break
                if (given[i] >= PER_ARTIST_MAX) continue
                val pool = s.pools[a.id] ?: continue
                val song = pool.songs.filter(::usable).randomOrNull(random) ?: continue
                others.add(song to a.id)
                take(song)
                given[i]++
                missing--
                progress = true
            }
            if (!progress) break
        }

        // El artista de cada canción para el reparto es el similar del que salió (una colaboración
        // cuenta como ese similar).
        val ordered = composeGeneric(others, anchorSongs, anchorFirst, previousArtist,
            { it.second }, random).map { it.first }.toMutableList()
        if (seedSong != null) ordered.add(0, seedSong)

        ordered.forEach { song ->
            song.id?.let { s.usedIds.add(it) }
            titleKey(song.title, song.artist)?.let { s.usedTitles.add(it) }
        }
        Log.d(TAG, "Tanda: ${ordered.size} canciones (${anchorSongs.size} del artista de partida)")
        return ordered
    }

    /** Llena la reserva de un artista hasta tener [need] canciones utilizables, si las hay. */
    private fun fill(pool: Pool, artistId: String, need: Int, usable: (Child) -> Boolean) {
        if (pool.albumIds == null || pool.name.isNullOrBlank()) {
            val artist = execute(browsing().getArtist(artistId))?.artist
            if (artist != null) {
                if (pool.name.isNullOrBlank()) pool.name = artist.name
                pool.albumIds = artist.albums.orEmpty()
                    .filter { it.isCompilation != true }
                    .mapNotNull { it.id }
            } else if (pool.albumIds == null) {
                pool.albumIds = emptyList()
            }
        }
        if (!pool.topFetched) {
            pool.topFetched = true
            val name = pool.name
            if (!name.isNullOrBlank()) {
                execute(browsing().getTopSongs(name, TOP_SONGS))?.topSongs?.songs.orEmpty()
                    .filter { it.artistId == artistId || it.artist.equals(name, ignoreCase = true) }
                    .forEach { song -> pool.add(song); if (pool.top.none { it.id == song.id }) pool.top.add(song) }
            }
        }
        var albums = 0
        while (pool.songs.count(usable) < need && albums < MAX_ALBUMS_PER_FILL) {
            val albumId = pool.albumIds.orEmpty().filter { it !in pool.fetchedAlbums }.randomOrNull() ?: break
            pool.fetchedAlbums.add(albumId)
            execute(browsing().getAlbum(albumId))?.album?.songs.orEmpty().forEach(pool::add)
            albums++
        }
    }

    private fun fetchSimilar(anchorId: String): List<ArtistRef> {
        val similar = execute(browsing().getArtistInfo2(anchorId))?.artistInfo2?.similarArtists.orEmpty()
        val seen = HashSet<String>()
        return similar.mapNotNull { a ->
            val id = a.id?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = a.name ?: ""
            if (id == anchorId || isVariousArtists(name) || !seen.add(id)) null else ArtistRef(id, name)
        }.take(SIMILAR_ARTISTS)
    }

    private fun execute(call: Call<ApiResponse>): io.github.jimenezgarciaca.nav4android.subsonic.models.SubsonicResponse? =
        try {
            val response = call.execute()
            if (response.isSuccessful) response.body()?.subsonicResponse else null
        } catch (e: Exception) {
            Log.w(TAG, "Petición fallida", e)
            null
        }

    /** "Various Artists" y equivalentes: no son un artista para hacer una radio. */
    @JvmStatic
    fun isVariousArtists(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val n = Normalizer.normalize(name, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
        return n in VARIOUS
    }

    private val VARIOUS = setOf("various artists", "various", "varios artistas", "varios", "artistas varios", "va", "v a")

    // ─────────────────────────────────────────────────────────────
    // Reparto y orden (lógica pura, probada en SimilarRadioTest)
    // ─────────────────────────────────────────────────────────────

    /**
     * Cuántas canciones pone cada similar en una tanda de [slots]: se sortea hueco a hueco con
     * peso decreciente según el puesto (el primero pesa [count], el último 1), sin pasar de [cap].
     */
    @JvmStatic
    fun planQuotas(count: Int, slots: Int, cap: Int, random: Random = Random.Default): IntArray {
        val quotas = IntArray(count)
        if (count == 0 || cap <= 0) return quotas
        repeat(slots) {
            var total = 0.0
            for (i in 0 until count) if (quotas[i] < cap) total += (count - i).toDouble()
            if (total <= 0.0) return quotas
            var r = random.nextDouble() * total
            var chosen = -1
            for (i in 0 until count) {
                if (quotas[i] >= cap) continue
                chosen = i
                r -= (count - i).toDouble()
                if (r < 0) break
            }
            quotas[chosen]++
        }
        return quotas
    }

    /**
     * Orden de la tanda: los similares repartidos de forma uniforme (las canciones de un mismo
     * artista quedan separadas) y el artista de partida intercalado una vez de cada
     * [ANCHOR_EVERY]: en las posiciones 0, 4, 8… si [anchorFirst], y si no en las 3, 7, 11…
     */
    fun <T> composeGeneric(
        others: List<T>,
        anchor: List<T>,
        anchorFirst: Boolean,
        previousArtist: String?,
        artistOf: (T) -> String?,
        random: Random = Random.Default
    ): List<T> {
        val spread = spreadGeneric(others, artistOf, if (anchorFirst) null else previousArtist, random)
        if (spread.isEmpty()) return anchor
        val out = ArrayList<T>(spread.size + anchor.size)
        val offset = if (anchorFirst) 0 else ANCHOR_EVERY - 1
        var a = 0
        var o = 0
        while (o < spread.size) {
            val p = out.size
            if (a < anchor.size && p >= offset && (p - offset) % ANCHOR_EVERY == 0) {
                out.add(anchor[a++])
            } else {
                out.add(spread[o++])
            }
        }
        return out
    }

    /** Reparte las canciones para separar las del mismo artista; evita [previousArtist] al principio. */
    fun <T> spreadGeneric(
        songs: List<T>,
        artistOf: (T) -> String?,
        previousArtist: String?,
        random: Random = Random.Default
    ): List<T> {
        val keyed = ArrayList<Pair<Double, T>>(songs.size)
        songs.groupBy(artistOf).values.forEach { group ->
            val offset = random.nextDouble()
            group.shuffled(random).forEachIndexed { j, song -> keyed.add((j + offset) / group.size to song) }
        }
        val list = keyed.sortedBy { it.first }.map { it.second }.toMutableList()
        for (i in list.indices) {
            val prev = if (i == 0) previousArtist else artistOf(list[i - 1])
            if (prev == null || artistOf(list[i]) != prev) continue
            val j = (i + 1 until list.size).firstOrNull { artistOf(list[it]) != prev } ?: continue
            list.add(i, list.removeAt(j))
        }
        return list
    }

    /**
     * Canción con la que empieza la radio del artista [artistId]: una al azar entre sus
     * [LEAD_FROM_TOP] más escuchadas ([top], en el orden del servidor; primero las que son suyas
     * por id) y, si no hay ninguna, una suya al azar entre [candidates]. Null si no hay nada suyo.
     */
    @JvmStatic
    fun pickLead(
        top: List<Child>,
        candidates: List<Child>,
        artistId: String,
        exclude: Set<String>,
        random: Random = Random.Default
    ): Child? = pickLeadGeneric(top, candidates, { it.id }, { it.artistId }, artistId, exclude, random)

    fun <T> pickLeadGeneric(
        top: List<T>,
        candidates: List<T>,
        idOf: (T) -> String?,
        artistOf: (T) -> String?,
        artistId: String,
        exclude: Set<String>,
        random: Random = Random.Default
    ): T? {
        val usable = top.filter { idOf(it).let { id -> id != null && id !in exclude } }
        val fromTop = (usable.filter { artistOf(it) == artistId }.ifEmpty { usable }).take(LEAD_FROM_TOP)
        if (fromTop.isNotEmpty()) return fromTop.random(random)
        val own = candidates.filter { artistOf(it) == artistId && idOf(it).let { id -> id != null && id !in exclude } }
        return if (own.isEmpty()) null else own.random(random)
    }

    /** Nombre del artista de la radio: el de la semilla o, si falta, el de una canción suya. */
    @JvmStatic
    fun artistName(seed: Seed, songs: List<Child>): String? =
        seed.title?.takeIf { it.isNotBlank() } ?: songs.firstOrNull { it.artistId == seed.id }?.artist

    /** Clave para detectar la misma canción en otra edición: título sin acentos ni "(Remastered…)". */
    @JvmStatic
    fun titleKey(title: String?, artist: String?): String? {
        if (title.isNullOrBlank()) return null
        fun norm(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[(\\[].*?[)\\]]"), " ")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
        return norm(title) + "|" + norm(artist ?: "")
    }

    // ─────────────────────────────────────────────────────────────
    // Método anterior: getSimilarSongs y getSimilarSongs2
    // ─────────────────────────────────────────────────────────────

    private fun legacyFirst(seed: Seed, seedSong: Child?, exclude: Set<String>, result: Result) {
        val excluded = HashSet(exclude)
        excluded.add(seed.id)
        seedSong?.id?.let { excluded.add(it) }
        if (seed.type == SeedType.ARTIST && seedSong == null) {
            legacyFirstForArtist(seed, excluded, result)
            return
        }
        fetchCandidates(seed) { candidates ->
            val batch = select(candidates, seed, excluded, seedSong?.artistId)
            result.onSongs(if (seedSong != null) listOf(seedSong) + batch else batch)
        }
    }

    private fun legacyFirstForArtist(seed: Seed, excluded: Set<String>, result: Result) {
        var candidates: List<Child>? = null
        var top: List<Child>? = if (seed.title.isNullOrBlank()) emptyList() else null
        // Las respuestas de Retrofit llegan al hilo principal, una detrás de otra.
        fun whenBoth() {
            val c = candidates ?: return
            val t = top ?: return
            val lead = pickLead(t, c, seed.id, excluded)
            if (lead == null) {
                result.onSongs(select(c, seed, excluded, null))
                return
            }
            val rest = HashSet(excluded)
            lead.id?.let { rest.add(it) }
            val leadKey = titleKey(lead.title, lead.artist)
            val others = if (leadKey == null) c else c.filter { titleKey(it.title, it.artist) != leadKey }
            result.onSongs(listOf(lead) + select(others, seed, rest, lead.artistId ?: lead.artist))
        }
        fetchCandidates(seed) { candidates = it; whenBoth() }
        if (top == null) {
            request(browsing().getTopSongs(seed.title, FETCH_TOP), "topSongs") { top = it; whenBoth() }
        }
    }

    private fun legacyNext(seed: Seed, exclude: Set<String>, lastArtistId: String?, result: Result) {
        val excluded = HashSet(exclude)
        excluded.add(seed.id)
        fetchCandidates(seed) { candidates ->
            result.onSongs(select(candidates, seed, excluded, lastArtistId))
        }
    }

    @JvmStatic
    fun select(
        candidates: List<Child>,
        seed: Seed,
        exclude: Set<String>,
        previousArtistId: String?,
        random: Random = Random.Default
    ): List<Child> = selectGeneric(
        candidates = candidates,
        idOf = { it.id },
        artistOf = { it.artistId ?: it.artist },
        albumOf = { it.albumId },
        titleKeyOf = { titleKey(it.title, it.artist) },
        seed = seed,
        exclude = exclude,
        previousArtist = previousArtistId,
        random = random
    )

    fun <T> selectGeneric(
        candidates: List<T>,
        idOf: (T) -> String?,
        artistOf: (T) -> String?,
        albumOf: (T) -> String?,
        titleKeyOf: (T) -> String?,
        seed: Seed,
        exclude: Set<String>,
        previousArtist: String?,
        random: Random = Random.Default
    ): List<T> {
        val seenIds = HashSet<String>()
        val seenTitles = HashSet<String>()
        val unique = ArrayList<T>()
        // En el orden del servidor (del más al menos parecido), sin barajar antes de elegir.
        for (c in candidates) {
            val id = idOf(c) ?: continue
            if (id in exclude || !seenIds.add(id)) continue
            if (seed.type == SeedType.ALBUM && albumOf(c) == seed.id) continue
            val key = titleKeyOf(c)
            if (key != null && !seenTitles.add(key)) continue
            unique.add(c)
        }

        val perArtist = HashMap<String, Int>()
        val limited = ArrayList<T>()
        for (c in unique) {
            if (limited.size >= BATCH) break
            val artist = artistOf(c) ?: ""
            val max = if (seed.artistId != null && artist == seed.artistId) SEED_ARTIST_MAX else OTHER_ARTIST_MAX
            val n = perArtist.getOrDefault(artist, 0)
            if (n >= max) continue
            perArtist[artist] = n + 1
            limited.add(c)
        }
        return spreadGeneric(limited, artistOf, previousArtist, random)
    }

    private fun fetchCandidates(seed: Seed, done: (List<Child>) -> Unit) {
        val primary: Call<ApiResponse>
        val primaryKind: String
        val secondary: (() -> Call<ApiResponse>)?
        val secondaryKind: String
        when (seed.type) {
            SeedType.TRACK, SeedType.ALBUM -> {
                primary = browsing().getSimilarSongs(seed.id, FETCH)
                primaryKind = "similarSongs"
                secondary = seed.artistId?.let { artistId -> { browsing().getSimilarSongs2(artistId, FETCH) } }
                secondaryKind = "similarSongs2"
            }
            SeedType.ARTIST -> {
                primary = browsing().getSimilarSongs2(seed.id, FETCH)
                primaryKind = "similarSongs2"
                secondary = { browsing().getSimilarSongs(seed.id, FETCH) }
                secondaryKind = "similarSongs"
            }
        }

        request(primary, primaryKind) { first ->
            if (first.size >= BATCH || secondary == null) {
                done(first)
            } else {
                request(secondary(), secondaryKind) { second -> done(first + second) }
            }
        }
    }

    private fun request(call: Call<ApiResponse>, kind: String, done: (List<Child>) -> Unit) {
        call.enqueue(object : Callback<ApiResponse> {
            override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                val body = response.body()?.subsonicResponse
                val songs = when (kind) {
                    "similarSongs" -> body?.similarSongs?.songs
                    "topSongs" -> body?.topSongs?.songs
                    else -> body?.similarSongs2?.songs
                }
                done(songs ?: emptyList())
            }

            override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
                Log.e(TAG, "$kind falló", t)
                done(emptyList())
            }
        })
    }

    private fun browsing() = App.getSubsonicClientInstance(false).browsingClient
}
