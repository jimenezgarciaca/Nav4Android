package io.github.jimenezgarciaca.nav4android.service

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.github.jimenezgarciaca.nav4android.model.Queue
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import kotlin.random.Random

/**
 * Cola en tres partes sobre la lista única de Media3.
 *
 * La lista del reproductor es siempre el orden de reproducción (el modo aleatorio de Media3
 * no se usa para ordenar; ver [QueueOps.applyShuffleMode]). Cada elemento lleva en sus extras:
 *
 * - [EXTRA_SECTION]: [SECTION_MANUAL] si se añadió a mano ("Reproducir a continuación" o
 *   "Añadir a la cola") y aún no ha sonado, [SECTION_PLAYED] si se añadió a mano y ya empezó a
 *   sonar, o [SECTION_CONTEXT] si viene del origen (álbum, playlist, mezcla...).
 *
 * - [EXTRA_CTX_POS]: posición en el origen, para deshacer el aleatorio. Las posiciones van de
 *   [POS_GAP] en [POS_GAP] para poder intercalar lo que se inserta después (mezclas).
 *
 * Invariante, que el servicio restablece en cada cambio de pista ([QueueOps.normalize]): lo
 * añadido a mano pendiente va seguido justo detrás del actual. Así, lo que suena es la parte 1,
 * el bloque a mano la parte 2 y el resto del origen la parte 3.
 *
 * Las funciones genéricas trabajan sobre cualquier tipo de elemento para poder probarlas sin
 * Android; las que reciben MediaItem o Player son las que usa la aplicación.
 */
object QueueSections {
    const val EXTRA_SECTION = "nav4_section"
    const val EXTRA_CTX_POS = "nav4_ctx_pos"
    const val EXTRA_CTX_TITLE = "nav4_ctx_title"
    const val EXTRA_RADIO_SEED = "nav4_radio_seed"
    const val SECTION_MANUAL = "manual"
    const val SECTION_PLAYED = "played"
    const val SECTION_CONTEXT = "ctx"
    const val POS_GAP = 1024

    enum class Kind { CONTEXT, MANUAL, PLAYED }

    // ─────────────────────────────────────────────────────────────
    // Etiquetas
    // ─────────────────────────────────────────────────────────────

    @JvmStatic
    fun isTagged(item: MediaItem): Boolean =
        item.mediaMetadata.extras?.containsKey(EXTRA_SECTION) == true

    @JvmStatic
    fun kindOf(item: MediaItem): Kind = kindOf(item.mediaMetadata.extras?.getString(EXTRA_SECTION))

    @JvmStatic
    fun kindOf(section: String?): Kind = when (section) {
        SECTION_MANUAL -> Kind.MANUAL
        SECTION_PLAYED -> Kind.PLAYED
        else -> Kind.CONTEXT
    }

    /** Añadido a mano y pendiente de sonar. */
    @JvmStatic
    fun isManual(item: MediaItem): Boolean = kindOf(item) == Kind.MANUAL

    @JvmStatic
    fun ctxPosOf(item: MediaItem): Int =
        item.mediaMetadata.extras?.getInt(EXTRA_CTX_POS, -1) ?: -1

    @JvmStatic
    fun sectionOf(item: MediaItem): String = sectionName(kindOf(item))

    @JvmStatic
    fun sectionName(kind: Kind): String = when (kind) {
        Kind.MANUAL -> SECTION_MANUAL
        Kind.PLAYED -> SECTION_PLAYED
        Kind.CONTEXT -> SECTION_CONTEXT
    }

    @JvmStatic
    fun isRadio(item: MediaItem?): Boolean =
        item?.mediaMetadata?.extras?.getString("type") == Constants.MEDIA_TYPE_RADIO

    @JvmStatic
    fun tag(item: MediaItem, kind: Kind, ctxPos: Int): MediaItem {
        val extras = item.mediaMetadata.extras?.let { Bundle(it) } ?: Bundle()
        extras.putString(EXTRA_SECTION, sectionName(kind))
        extras.putInt(EXTRA_CTX_POS, ctxPos)
        return item.buildUpon()
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }

    @JvmStatic
    fun tagManual(items: List<MediaItem>): List<MediaItem> = items.map { tag(it, Kind.MANUAL, -1) }

    /** Origen desde la posición [firstIndex] (en unidades de elemento, no de [POS_GAP]). */
    @JvmStatic
    @JvmOverloads
    fun tagContext(items: List<MediaItem>, firstIndex: Int = 0): List<MediaItem> =
        items.mapIndexed { i, item -> tag(item, Kind.CONTEXT, (firstIndex + i) * POS_GAP) }

    /** Primer índice libre para añadir al final del origen. */
    @JvmStatic
    fun nextContextIndex(player: Player): Int {
        val max = itemsOf(player).maxOfOrNull { ctxPosOf(it) } ?: -1
        return if (max < 0) 0 else max / POS_GAP + 1
    }

    /** Marca el nombre del origen en un elemento; el servicio lo guarda al colocar el origen. */
    @JvmStatic
    fun withContextTitle(item: MediaItem, title: String): MediaItem {
        val extras = item.mediaMetadata.extras?.let { Bundle(it) } ?: Bundle()
        extras.putString(EXTRA_CTX_TITLE, title)
        return item.buildUpon()
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }

    /** Marca el origen como radio de música parecida (SimilarRadio.Seed codificada). */
    @JvmStatic
    fun withRadioSeed(item: MediaItem, seed: String): MediaItem {
        val extras = item.mediaMetadata.extras?.let { Bundle(it) } ?: Bundle()
        extras.putString(EXTRA_RADIO_SEED, seed)
        return item.buildUpon()
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }

    @JvmStatic
    fun radioSeedOf(items: List<MediaItem>): String? =
        items.firstNotNullOfOrNull { it.mediaMetadata.extras?.getString(EXTRA_RADIO_SEED) }

    /**
     * Nombre del origen para "Siguiente de: …": el que trae la lista o, si todo es del mismo
     * álbum o del mismo artista, ese álbum o artista. Null si no hay un nombre claro.
     */
    @JvmStatic
    fun contextTitleOf(items: List<MediaItem>): String? {
        items.firstNotNullOfOrNull { it.mediaMetadata.extras?.getString(EXTRA_CTX_TITLE) }?.let { return it }
        if (items.isEmpty()) return null
        val extras = items.map { it.mediaMetadata.extras }
        val albumId = extras.first()?.getString("albumId")
        if (albumId != null && extras.all { it?.getString("albumId") == albumId }) {
            return extras.first()?.getString("album")
        }
        val artistId = extras.first()?.getString("artistId")
        if (items.size > 1 && artistId != null && extras.all { it?.getString("artistId") == artistId }) {
            return extras.first()?.getString("artist")
        }
        return null
    }

    /** Copia las etiquetas de [from] a [to] (al volver a mapear un elemento, p. ej. al descargarse). */
    @JvmStatic
    fun copyTags(from: MediaItem, to: MediaItem): MediaItem =
        if (isTagged(from)) tag(to, kindOf(from), ctxPosOf(from)) else to

    /** Mapea las filas guardadas de la cola conservando su parte y su posición en el origen. */
    @JvmStatic
    fun mapStoredRows(rows: List<Queue>?): List<MediaItem> {
        if (rows.isNullOrEmpty()) return emptyList()
        val items = ArrayList<MediaItem>(rows.size)
        rows.forEachIndexed { i, row ->
            try {
                val mapped = MappingUtil.mapMediaItem(row)
                items.add(tag(mapped, kindOf(row.section), row.ctxPos ?: (i * POS_GAP)))
            } catch (e: Exception) {
                // Igual que MappingUtil.mapMediaItems: una fila que no se puede mapear no
                // impide restaurar el resto.
            }
        }
        return items
    }

    // ─────────────────────────────────────────────────────────────
    // Lectura del reproductor
    // ─────────────────────────────────────────────────────────────

    @JvmStatic
    fun itemsOf(player: Player): List<MediaItem> =
        (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }

    /** Número de elementos a mano pendientes seguidos detrás del actual (la parte 2). */
    @JvmStatic
    fun manualCountAfterCurrent(player: Player): Int =
        manualBlockLength(itemsOf(player), player.currentMediaItemIndex) { kindOf(it) }

    // ─────────────────────────────────────────────────────────────
    // Lógica pura (probada en QueueSectionsTest)
    // ─────────────────────────────────────────────────────────────

    fun <T> manualBlockLength(items: List<T>, current: Int, kind: (T) -> Kind): Int {
        if (current < 0) return 0
        var n = 0
        var i = current + 1
        while (i < items.size && kind(items[i]) == Kind.MANUAL) {
            n++
            i++
        }
        return n
    }

    /** Dónde va "Añadir a la cola": al final del bloque a mano. */
    fun <T> addToQueueIndex(items: List<T>, current: Int, kind: (T) -> Kind): Int =
        if (current < 0) items.size else current + 1 + manualBlockLength(items, current, kind)

    /** Todo lo añadido a mano pendiente (esté donde esté, salvo el actual), en su orden. */
    fun <T> pendingManual(items: List<T>, current: Int, kind: (T) -> Kind): List<T> =
        items.filterIndexed { i, item -> i != current && kind(item) == Kind.MANUAL }

    /**
     * Movimientos (desde, hasta) que dejan lo añadido a mano pendiente seguido detrás del
     * actual, en su orden. Con "anterior" o al saltar a otra canción, el bloque se queda atrás o
     * delante; así vuelve a sonar justo después de lo actual. Los índices de cada movimiento se
     * refieren a la lista resultante del anterior (como Player.moveMediaItem).
     */
    fun <T> normalizeMoves(items: List<T>, current: Int, kind: (T) -> Kind): List<Pair<Int, Int>> {
        if (current !in items.indices) return emptyList()
        val list = items.toMutableList()
        var cur = current
        val currentItem = items[current]
        val pending = pendingManual(items, current, kind)
        val moves = ArrayList<Pair<Int, Int>>()
        pending.forEachIndexed { k, item ->
            val from = indexOfIdentity(list, item, cur)
            val to = if (from < cur) cur + k else cur + 1 + k
            if (from != to) {
                moves.add(Pair(from, to))
                list.add(to, list.removeAt(from))
                cur = indexOfIdentity(list, currentItem, -1)
            }
        }
        return moves
    }

    // Localiza un elemento concreto (no uno igual): los repetidos son objetos distintos.
    private fun <T> indexOfIdentity(list: List<T>, item: T, skip: Int): Int {
        for (i in list.indices) if (i != skip && list[i] === item) return i
        return list.indexOfFirst { it === item }
    }

    /**
     * Orden al empezar un origen nuevo en [start]: lo anterior del origen, el elegido, lo que
     * se había añadido a mano y el resto del origen. Con aleatorio activo, el elegido va primero,
     * después lo añadido a mano y el resto del origen barajado.
     */
    fun <T> arrangeNewContext(
        context: List<T>,
        start: Int,
        manual: List<T>,
        shuffle: Boolean,
        random: Random = Random.Default
    ): Pair<List<T>, Int> {
        if (context.isEmpty()) return Pair(manual, 0)
        val s = start.coerceIn(0, context.size - 1)
        if (shuffle) {
            val rest = (context.subList(0, s) + context.subList(s + 1, context.size)).shuffled(random)
            return Pair(listOf(context[s]) + manual + rest, 0)
        }
        val arranged = ArrayList<T>(context.size + manual.size)
        arranged.addAll(context.subList(0, s + 1))
        arranged.addAll(manual)
        arranged.addAll(context.subList(s + 1, context.size))
        return Pair(arranged, s)
    }

    /**
     * Activar el aleatorio: el actual queda delante, sigue lo añadido a mano pendiente y después
     * el resto del origen (también lo ya escuchado) barajado. Lo añadido a mano que ya sonó se
     * descarta.
     */
    fun <T> shuffleOn(
        items: List<T>,
        current: Int,
        kind: (T) -> Kind,
        random: Random = Random.Default
    ): List<T> {
        if (current !in items.indices) return items
        val manual = pendingManual(items, current, kind)
        val context = items.filterIndexed { i, item -> i != current && kind(item) == Kind.CONTEXT }
        return listOf(items[current]) + manual + context.shuffled(random)
    }

    /**
     * Desactivar el aleatorio: el origen vuelve a su orden. Lo que en el origen va antes del
     * actual pasa a ser lo anterior y lo que va después, lo siguiente, detrás de lo añadido a
     * mano. Si lo actual se añadió a mano, la referencia es la última canción del origen que
     * sonó antes, que queda entre lo anterior. Devuelve la lista y la nueva posición del actual.
     */
    fun <T> shuffleOff(
        items: List<T>,
        current: Int,
        kind: (T) -> Kind,
        ctxPos: (T) -> Int
    ): Pair<List<T>, Int> {
        if (current !in items.indices) return Pair(items, current)
        val currentItem = items[current]
        val currentIsContext = kind(currentItem) == Kind.CONTEXT
        val pivot = if (currentIsContext) ctxPos(currentItem) else
            items.subList(0, current).lastOrNull { kind(it) == Kind.CONTEXT }?.let(ctxPos) ?: Int.MIN_VALUE
        val manual = pendingManual(items, current, kind)
        val context = items.filterIndexed { i, item -> i != current && kind(item) == Kind.CONTEXT }
            .sortedBy(ctxPos)
        val before = context.filter { if (currentIsContext) ctxPos(it) < pivot else ctxPos(it) <= pivot }
        val after = context.filter { if (currentIsContext) ctxPos(it) >= pivot else ctxPos(it) > pivot }
        return Pair(before + listOf(currentItem) + manual + after, before.size)
    }

    /**
     * Parte que corresponde a un elemento tras moverlo a [to] (lista ya reordenada). Pasa a mano
     * si cae dentro del bloque a mano; un elemento a mano que se suelta justo detrás del bloque
     * sigue siendo a mano. Lo que cae antes del actual conserva su parte.
     */
    fun <T> manualAfterMove(
        items: List<T>,
        current: Int,
        to: Int,
        wasManual: Boolean,
        kind: (T) -> Kind
    ): Boolean {
        if (current < 0 || to <= current) return wasManual
        // Bloque a mano sin contar el elemento movido.
        var count = 0
        var i = current + 1
        while (i < items.size) {
            if (i != to) {
                if (kind(items[i]) != Kind.MANUAL) break
                count++
            }
            i++
        }
        val lastSlot = current + count + if (wasManual) 1 else 0
        return to <= lastSlot && (wasManual || count > 0)
    }
}
