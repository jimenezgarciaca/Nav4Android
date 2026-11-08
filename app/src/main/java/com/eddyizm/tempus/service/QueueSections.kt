package com.eddyizm.tempus.service

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.eddyizm.tempus.model.Queue
import com.eddyizm.tempus.util.Constants
import com.eddyizm.tempus.util.MappingUtil
import kotlin.random.Random

/**
 * Cola en tres partes sobre la lista única de Media3.
 *
 * La lista del reproductor es siempre el orden de reproducción (el modo aleatorio de Media3
 * no se usa para ordenar; ver [QueueOps.applyShuffleMode]). Cada elemento lleva en sus extras:
 *
 * - [EXTRA_SECTION]: [SECTION_MANUAL] si se añadió a mano ("Reproducir a continuación" o
 *   "Añadir a la cola") o [SECTION_CONTEXT] si viene del origen que se está reproduciendo
 *   (álbum, playlist, mezcla...).
 *
 * - [EXTRA_CTX_POS]: posición del elemento en su origen, para deshacer el aleatorio.
 *
 * Invariante: los elementos a mano pendientes van seguidos justo detrás del actual. Así, lo
 * que suena es la parte 1, el bloque a mano la parte 2 y el resto del origen la parte 3.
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
    const val SECTION_CONTEXT = "ctx"

    // ─────────────────────────────────────────────────────────────
    // Etiquetas
    // ─────────────────────────────────────────────────────────────

    @JvmStatic
    fun isTagged(item: MediaItem): Boolean =
        item.mediaMetadata.extras?.containsKey(EXTRA_SECTION) == true

    @JvmStatic
    fun isManual(item: MediaItem): Boolean =
        item.mediaMetadata.extras?.getString(EXTRA_SECTION) == SECTION_MANUAL

    @JvmStatic
    fun ctxPosOf(item: MediaItem): Int =
        item.mediaMetadata.extras?.getInt(EXTRA_CTX_POS, -1) ?: -1

    @JvmStatic
    fun sectionOf(item: MediaItem): String =
        if (isManual(item)) SECTION_MANUAL else SECTION_CONTEXT

    @JvmStatic
    fun isRadio(item: MediaItem?): Boolean =
        item?.mediaMetadata?.extras?.getString("type") == Constants.MEDIA_TYPE_RADIO

    @JvmStatic
    fun tag(item: MediaItem, manual: Boolean, ctxPos: Int): MediaItem {
        val extras = item.mediaMetadata.extras?.let { Bundle(it) } ?: Bundle()
        extras.putString(EXTRA_SECTION, if (manual) SECTION_MANUAL else SECTION_CONTEXT)
        extras.putInt(EXTRA_CTX_POS, ctxPos)
        return item.buildUpon()
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }

    @JvmStatic
    fun tagManual(items: List<MediaItem>): List<MediaItem> = items.map { tag(it, true, -1) }

    @JvmStatic
    fun tagContext(items: List<MediaItem>, firstPos: Int = 0): List<MediaItem> =
        items.mapIndexed { i, item -> tag(item, false, firstPos + i) }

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
        if (isTagged(from)) tag(to, isManual(from), ctxPosOf(from)) else to

    /** Mapea las filas guardadas de la cola conservando su parte y su posición en el origen. */
    @JvmStatic
    fun mapStoredRows(rows: List<Queue>?): List<MediaItem> {
        if (rows.isNullOrEmpty()) return emptyList()
        val items = ArrayList<MediaItem>(rows.size)
        rows.forEachIndexed { i, row ->
            try {
                val mapped = MappingUtil.mapMediaItem(row)
                items.add(tag(mapped, row.section == SECTION_MANUAL, row.ctxPos ?: i))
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

    /** Número de elementos a mano seguidos detrás del actual (la parte 2). */
    @JvmStatic
    fun manualCountAfterCurrent(player: Player): Int =
        manualBlockLength(itemsOf(player), player.currentMediaItemIndex) { isManual(it) }

    @JvmStatic
    fun maxCtxPos(player: Player): Int =
        itemsOf(player).maxOfOrNull { ctxPosOf(it) } ?: -1

    // ─────────────────────────────────────────────────────────────
    // Lógica pura (probada en QueueSectionsTest)
    // ─────────────────────────────────────────────────────────────

    fun <T> manualBlockLength(items: List<T>, current: Int, isManual: (T) -> Boolean): Int {
        if (current < 0) return 0
        var n = 0
        var i = current + 1
        while (i < items.size && isManual(items[i])) {
            n++
            i++
        }
        return n
    }

    /** Dónde va "Añadir a la cola": al final del bloque a mano. */
    fun <T> addToQueueIndex(items: List<T>, current: Int, isManual: (T) -> Boolean): Int =
        if (current < 0) items.size else current + 1 + manualBlockLength(items, current, isManual)

    /** Elementos a mano pendientes (detrás del actual) que se conservan al cambiar de origen. */
    fun <T> pendingManual(items: List<T>, current: Int, isManual: (T) -> Boolean): List<T> {
        if (current < 0) return emptyList()
        return items.drop(current + 1).filter(isManual)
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
     * Activar el aleatorio: el actual queda delante, sigue el bloque a mano intacto y después
     * el resto del origen (también lo ya escuchado) barajado. Lo escuchado a mano se descarta.
     */
    fun <T> shuffleOn(
        items: List<T>,
        current: Int,
        isManual: (T) -> Boolean,
        random: Random = Random.Default
    ): List<T> {
        if (current !in items.indices) return items
        val block = manualBlockLength(items, current, isManual)
        val manual = items.subList(current + 1, current + 1 + block)
        val context = items.filterIndexed { i, item -> i != current && !isManual(item) }
        return listOf(items[current]) + manual + context.shuffled(random)
    }

    /**
     * Desactivar el aleatorio: el origen vuelve a su orden. Lo que en el origen va antes del
     * actual pasa a ser lo anterior y lo que va después, lo siguiente, detrás del bloque a mano.
     * Devuelve la lista y la nueva posición del actual.
     */
    fun <T> shuffleOff(
        items: List<T>,
        current: Int,
        isManual: (T) -> Boolean,
        ctxPos: (T) -> Int
    ): Pair<List<T>, Int> {
        if (current !in items.indices) return Pair(items, current)
        val currentItem = items[current]
        val pivot = if (!isManual(currentItem)) ctxPos(currentItem) else
            items.subList(0, current).lastOrNull { !isManual(it) }?.let(ctxPos) ?: -1
        val block = manualBlockLength(items, current, isManual)
        val manual = items.subList(current + 1, current + 1 + block)
        val context = items.filterIndexed { i, item -> i != current && !isManual(item) }
            .sortedBy(ctxPos)
        val before = context.filter { ctxPos(it) < pivot }
        val after = context.filter { ctxPos(it) >= pivot }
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
        isManual: (T) -> Boolean
    ): Boolean {
        if (current < 0 || to <= current) return wasManual
        // Bloque a mano sin contar el elemento movido.
        var count = 0
        var i = current + 1
        while (i < items.size) {
            if (i != to) {
                if (!isManual(items[i])) break
                count++
            }
            i++
        }
        val lastSlot = current + count + if (wasManual) 1 else 0
        return to <= lastSlot && (wasManual || count > 0)
    }
}
