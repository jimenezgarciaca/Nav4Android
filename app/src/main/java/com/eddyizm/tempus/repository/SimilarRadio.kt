package com.eddyizm.tempus.repository

import android.util.Log
import com.eddyizm.tempus.App
import com.eddyizm.tempus.subsonic.base.ApiResponse
import com.eddyizm.tempus.subsonic.models.Child
import com.eddyizm.tempus.util.Constants.SeedType
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.text.Normalizer
import java.util.Locale
import kotlin.random.Random

/**
 * Radio de música parecida desde una canción, un álbum o un artista.
 *
 * Reglas:
 *
 * - Desde una canción, la radio empieza por ella (la semilla); desde un artista, por una de sus
 *   [LEAD_FROM_TOP] canciones más escuchadas según el servidor (getTopSongs) o, si no da ninguna,
 *   por una suya de entre las parecidas; desde un álbum, por la primera parecida.
 *
 * - Se quitan la semilla, las canciones del álbum de partida y las repetidas (mismo id, o mismo
 *   título y artista en otra edición), y lo que ya está en la cola.
 *
 * - En cada tanda, el artista de partida aparece como mucho [SEED_ARTIST_MAX] veces y cualquier
 *   otro artista [OTHER_ARTIST_MAX] veces.
 *
 * - No suenan dos seguidas del mismo artista mientras haya alternativa.
 *
 * - Al quedar [EXTEND_WHEN_LEFT] canciones se pide otra tanda, siempre desde la semilla y no
 *   desde la última canción, para que la radio no se aleje de lo que se eligió.
 *
 * Las búsquedas usan getSimilarSongs y getSimilarSongs2 del servidor; si no devuelven nada, la
 * tanda queda vacía.
 */
object SimilarRadio {
    private const val TAG = "SimilarRadio"

    const val BATCH = 50
    const val SEED_ARTIST_MAX = 10
    const val OTHER_ARTIST_MAX = 4
    const val EXTEND_WHEN_LEFT = 5
    const val LEAD_FROM_TOP = 5
    private const val FETCH = 150
    private const val FETCH_TOP = 20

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

    /**
     * Primera tanda. Desde una canción, [seedSong] va delante. [exclude] son ids que no deben
     * repetirse (lo que ya suena).
     */
    @JvmStatic
    fun first(seed: Seed, seedSong: Child?, exclude: Set<String>, result: Result) {
        val excluded = HashSet(exclude)
        excluded.add(seed.id)
        seedSong?.id?.let { excluded.add(it) }
        if (seed.type == SeedType.ARTIST && seedSong == null) {
            firstForArtist(seed, excluded, result)
            return
        }
        fetchCandidates(seed) { candidates ->
            val batch = select(candidates, seed, excluded, seedSong?.artistId)
            result.onSongs(if (seedSong != null) listOf(seedSong) + batch else batch)
        }
    }

    /**
     * Primera tanda de la radio de un artista: las parecidas y sus canciones más escuchadas se
     * piden a la vez; la radio empieza por una de estas ([pickLead]).
     */
    private fun firstForArtist(seed: Seed, excluded: Set<String>, result: Result) {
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

    /** Tanda siguiente, otra vez desde la semilla. [lastArtistId] evita repetir artista en la unión. */
    @JvmStatic
    fun next(seed: Seed, exclude: Set<String>, lastArtistId: String?, result: Result) {
        val excluded = HashSet(exclude)
        excluded.add(seed.id)
        fetchCandidates(seed) { candidates ->
            result.onSongs(select(candidates, seed, excluded, lastArtistId))
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Selección (lógica pura, probada en SimilarRadioTest)
    // ─────────────────────────────────────────────────────────────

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

    /**
     * Canción con la que empieza la radio del artista [artistId]: una al azar entre sus
     * [LEAD_FROM_TOP] más escuchadas ([top], en el orden del servidor; primero las que son suyas
     * por id) y, si no hay ninguna, una suya al azar entre las parecidas. Null si no hay nada suyo.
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
        for (c in candidates.shuffled(random)) {
            val id = idOf(c) ?: continue
            if (id in exclude || !seenIds.add(id)) continue
            if (seed.type == SeedType.ALBUM && albumOf(c) == seed.id) continue
            val key = titleKeyOf(c)
            if (key != null && !seenTitles.add(key)) continue
            unique.add(c)
        }

        // Límites por artista.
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

        // Sin dos seguidas del mismo artista mientras haya alternativa: en cada paso se toma el
        // artista distinto del anterior al que más canciones le quedan (a igualdad, el que salió
        // antes en el barajado). Así solo se repite artista si no hay otra forma de colocarlas.
        val byArtist = LinkedHashMap<String?, ArrayDeque<IndexedValue<T>>>()
        limited.withIndex().forEach { byArtist.getOrPut(artistOf(it.value)) { ArrayDeque() }.add(it) }
        val choice = compareBy<Map.Entry<String?, ArrayDeque<IndexedValue<T>>>> { it.value.size }
            .thenByDescending { it.value.first().index }
        val ordered = ArrayList<T>(limited.size)
        var last = previousArtist
        repeat(limited.size) {
            val available = byArtist.entries.filter { it.value.isNotEmpty() }
            val entry = available.filter { it.key == null || it.key != last }.maxWithOrNull(choice)
                ?: available.maxWith(choice)
            ordered.add(entry.value.removeFirst().value)
            last = entry.key
        }
        return ordered
    }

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
    // Servidor
    // ─────────────────────────────────────────────────────────────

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
