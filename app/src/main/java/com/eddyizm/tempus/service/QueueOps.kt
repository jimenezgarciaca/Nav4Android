package com.eddyizm.tempus.service

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import com.eddyizm.tempus.service.QueueSections.Kind
import com.eddyizm.tempus.util.MappingUtil
import com.eddyizm.tempus.util.Preferences
import kotlin.random.Random

/**
 * Operaciones de la cola en tres partes ([QueueSections]) sobre un Player: el ExoPlayer del
 * servicio o el MediaBrowser de la interfaz. Se llaman desde el hilo principal.
 */
@UnstableApi
object QueueOps {
    private const val TAG = "QueueOps"

    private val kind: (MediaItem) -> Kind = { QueueSections.kindOf(it) }

    // ─────────────────────────────────────────────────────────────
    // Añadir
    // ─────────────────────────────────────────────────────────────

    /** "Reproducir a continuación": justo detrás del actual, como añadido a mano. */
    @JvmStatic
    fun playNext(player: Player, items: List<MediaItem>) {
        addManual(player, items, playNext = true)
    }

    /** "Añadir a la cola": al final de lo añadido a mano, antes del resto del origen. */
    @JvmStatic
    fun addToQueue(player: Player, items: List<MediaItem>) {
        addManual(player, items, playNext = false)
    }

    private fun addManual(player: Player, items: List<MediaItem>, playNext: Boolean) {
        if (items.isEmpty()) return
        // Con una radio sonando, lo añadido va a la cola de canciones guardada, no detrás de la emisora.
        if (QueueSections.isRadio(player.currentMediaItem)) {
            RadioQueueHolder.addManual(items, playNext)
            return
        }
        val tagged = QueueSections.tagManual(items)
        val current = player.currentMediaItemIndex
        if (current == C.INDEX_UNSET || player.mediaItemCount == 0) {
            // Cola vacía: no hay origen, así que tampoco radio de música parecida que ampliar.
            Preferences.setSimilarRadioSeed(null)
            Preferences.setQueueContextTitle(null)
            player.addMediaItems(tagged)
            return
        }
        val index = if (playNext) current + 1 else
            QueueSections.addToQueueIndex(QueueSections.itemsOf(player), current, kind)
        player.addMediaItems(index.coerceAtMost(player.mediaItemCount), tagged)
    }

    /**
     * Amplía el origen detrás de lo añadido a mano (mezcla instantánea, reproducción continua).
     * Las posiciones se intercalan detrás de la canción del origen que suena, para que al quitar
     * el aleatorio sigan en ese sitio.
     */
    @JvmStatic
    fun insertContext(player: Player, items: List<MediaItem>) {
        if (items.isEmpty()) return
        val current = player.currentMediaItemIndex
        if (current == C.INDEX_UNSET || player.mediaItemCount == 0) {
            player.addMediaItems(QueueSections.tagContext(items))
            return
        }
        val list = QueueSections.itemsOf(player)
        val anchor = list.subList(0, current + 1).lastOrNull { kind(it) == Kind.CONTEXT }
            ?.let { QueueSections.ctxPosOf(it) } ?: -1
        val tagged = if (anchor >= 0 && items.size < QueueSections.POS_GAP) {
            items.mapIndexed { i, item -> QueueSections.tag(item, Kind.CONTEXT, anchor + 1 + i) }
        } else {
            QueueSections.tagContext(items, QueueSections.nextContextIndex(player))
        }
        val index = QueueSections.addToQueueIndex(list, current, kind)
        player.addMediaItems(index.coerceAtMost(player.mediaItemCount), tagged)
    }

    /** Añade al final como parte del origen (ampliación de la radio de música parecida). */
    @JvmStatic
    fun appendContext(player: Player, items: List<MediaItem>) {
        if (items.isEmpty()) return
        player.addMediaItems(QueueSections.tagContext(items, QueueSections.nextContextIndex(player)))
    }

    // ─────────────────────────────────────────────────────────────
    // Editar
    // ─────────────────────────────────────────────────────────────

    @JvmStatic
    fun remove(player: Player, index: Int) {
        if (index !in 0 until player.mediaItemCount) return
        if (index == player.currentMediaItemIndex || player.mediaItemCount <= 1) return
        player.removeMediaItem(index)
    }

    /**
     * Mueve un elemento y le asigna la parte que corresponde al sitio donde cae. Se ejecuta en
     * el servicio (comando propio), donde los elementos tienen su URI completa para sustituirlos.
     */
    @JvmStatic
    fun move(player: Player, from: Int, to: Int) {
        val count = player.mediaItemCount
        if (from !in 0 until count || to !in 0 until count || from == to) return
        val moved = player.getMediaItemAt(from)
        val movedKind = kind(moved)
        val wasManual = movedKind == Kind.MANUAL
        val isCurrent = from == player.currentMediaItemIndex
        player.moveMediaItem(from, to)
        if (!isCurrent) {
            val items = QueueSections.itemsOf(player)
            val current = player.currentMediaItemIndex
            val manual = QueueSections.manualAfterMove(items, current, to, wasManual, kind)
            if (manual != wasManual) {
                val newKind = if (manual) Kind.MANUAL else Kind.CONTEXT
                val ctxPos = if (manual) -1 else QueueSections.nextContextIndex(player) * QueueSections.POS_GAP
                player.replaceMediaItem(to, QueueSections.tag(player.getMediaItemAt(to), newKind, ctxPos))
            }
        }
        normalize(player)
    }

    /** Vacía todo lo pendiente sin cortar lo que suena. */
    @JvmStatic
    fun clearUpcoming(player: Player) {
        val current = player.currentMediaItemIndex
        val count = player.mediaItemCount
        if (current == C.INDEX_UNSET || current + 1 >= count) return
        player.removeMediaItems(current + 1, count)
    }

    /** Baraja una vez lo pendiente del origen; lo añadido a mano no se toca. Solo en el servicio. */
    @JvmStatic
    fun shuffleUpcomingOnce(player: Player) {
        val current = player.currentMediaItemIndex
        if (current == C.INDEX_UNSET) return
        val start = current + 1 + QueueSections.manualCountAfterCurrent(player)
        val end = player.mediaItemCount
        if (end - start < 2) return
        val upcoming = (start until end).map { player.getMediaItemAt(it) }.shuffled()
        player.replaceMediaItems(start, end, upcoming)
    }

    /**
     * Restablece la invariante tras un cambio de pista o un movimiento: lo añadido a mano
     * pendiente vuelve a quedar seguido justo detrás de lo que suena. Solo en el servicio.
     */
    @JvmStatic
    fun normalize(player: Player) {
        val current = player.currentMediaItemIndex
        if (current == C.INDEX_UNSET || QueueSections.isRadio(player.currentMediaItem)) return
        val moves = QueueSections.normalizeMoves(QueueSections.itemsOf(player), current, kind)
        moves.forEach { (from, to) -> player.moveMediaItem(from, to) }
        if (moves.isNotEmpty()) Log.d(TAG, "normalize: ${moves.size} movimiento(s)")
    }

    /**
     * Lo añadido a mano que ya ha sonado deja de estar pendiente. Se marca al dejar de sonar,
     * no al empezar, para no sustituir el elemento que está reproduciéndose.
     */
    @JvmStatic
    fun markPlayed(player: Player, item: MediaItem, lastIndex: Int) {
        val current = player.currentMediaItemIndex
        var index = (0 until player.mediaItemCount).firstOrNull { it != current && player.getMediaItemAt(it) === item }
        // El elemento pudo sustituirse mientras sonaba (p. ej. al marcarlo como favorito).
        if (index == null && lastIndex in 0 until player.mediaItemCount && lastIndex != current &&
            player.getMediaItemAt(lastIndex).mediaId == item.mediaId) {
            index = lastIndex
        }
        if (index == null) return
        val target = player.getMediaItemAt(index)
        if (!QueueSections.isManual(target)) return
        player.replaceMediaItem(index, QueueSections.tag(target, Kind.PLAYED, QueueSections.ctxPosOf(target)))
    }

    // ─────────────────────────────────────────────────────────────
    // Origen nuevo
    // ─────────────────────────────────────────────────────────────

    /**
     * Lo añadido a mano que debe sobrevivir a un origen nuevo. Si suena una radio, la cola de
     * canciones está guardada en [RadioQueueHolder] y se toma de allí.
     */
    @JvmStatic
    fun retainedManual(player: Player): List<MediaItem> {
        val snapshot = if (QueueSections.isRadio(player.currentMediaItem)) RadioQueueHolder.snapshot else null
        val (items, current) = if (snapshot != null) {
            Pair(snapshot.items, snapshot.index)
        } else {
            Pair(QueueSections.itemsOf(player), player.currentMediaItemIndex)
        }
        return QueueSections.pendingManual(items, current, kind)
    }

    /**
     * Coloca un origen nuevo (elementos sin etiquetar) respetando lo añadido a mano y el modo
     * aleatorio. Lo llama el servicio en onSetMediaItems.
     */
    @JvmStatic
    fun arrangeNewContext(
        player: Player,
        context: List<MediaItem>,
        startIndex: Int
    ): Pair<List<MediaItem>, Int> {
        Preferences.setQueueContextTitle(QueueSections.contextTitleOf(context))
        // Un origen nuevo termina la radio de música parecida salvo que sea otra radio.
        Preferences.setSimilarRadioSeed(QueueSections.radioSeedOf(context))
        val tagged = QueueSections.tagContext(context)
        val manual = retainedManual(player)
        return QueueSections.arrangeNewContext(tagged, startIndex, manual, player.shuffleModeEnabled)
    }

    /** True si la lista ya viene ordenada y etiquetada (restauraciones), y no hay que colocarla. */
    @JvmStatic
    fun isArranged(items: List<MediaItem>): Boolean = items.any { QueueSections.isTagged(it) }

    // ─────────────────────────────────────────────────────────────
    // Aleatorio propio (solo en el servicio)
    // ─────────────────────────────────────────────────────────────

    /**
     * El modo aleatorio de Media3 queda como indicador: el orden aleatorio que aplica ExoPlayer
     * es siempre el de la lista, y al cambiar el indicador se reordena la propia lista. Así la
     * pantalla de cola, Android Auto y la notificación ven el orden real.
     */
    @JvmStatic
    fun keepPlaylistOrder(player: ExoPlayer) {
        val timeline = player.currentTimeline
        val count = player.mediaItemCount
        if (timeline.isEmpty || count == 0) return
        var ordered = timeline.getFirstWindowIndex(true) == 0
        var w = 0
        while (ordered && w < count - 1) {
            ordered = timeline.getNextWindowIndex(w, Player.REPEAT_MODE_OFF, true) == w + 1
            w++
        }
        if (!ordered) {
            player.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(count))
        }
    }

    @JvmStatic
    fun applyShuffleMode(player: ExoPlayer, enabled: Boolean) {
        val current = player.currentMediaItemIndex
        val count = player.mediaItemCount
        if (current == C.INDEX_UNSET || count < 2) return
        val items = QueueSections.itemsOf(player)
        if (items.any { QueueSections.isRadio(it) }) return

        val (arranged, newCurrent) = if (enabled) {
            Pair(QueueSections.shuffleOn(items, current, kind, Random.Default), 0)
        } else {
            QueueSections.shuffleOff(items, current, kind) { QueueSections.ctxPosOf(it) }
        }
        replaceAround(player, current, arranged, newCurrent)
        Log.d(TAG, "aleatorio ${if (enabled) "activado" else "desactivado"}: ${arranged.size} elementos")
    }

    /**
     * Sustituye todo menos el elemento que suena, que queda en [newCurrent] de [arranged] sin
     * interrumpirse.
     */
    private fun replaceAround(player: ExoPlayer, current: Int, arranged: List<MediaItem>, newCurrent: Int) {
        val count = player.mediaItemCount
        // Lo posterior primero, para no mover el índice del actual mientras se sustituye.
        player.replaceMediaItems(current + 1, count, arranged.subList(newCurrent + 1, arranged.size))
        player.replaceMediaItems(0, current, arranged.subList(0, newCurrent))
    }

    // ─────────────────────────────────────────────────────────────
    // Utilidades
    // ─────────────────────────────────────────────────────────────

    /** Vuelve a mapear desde sus metadatos (con URI completa) y conserva las etiquetas. */
    @JvmStatic
    fun remap(item: MediaItem): MediaItem? {
        val child = MappingUtil.mapToChild(item) ?: return null
        return try {
            QueueSections.copyTags(item, MappingUtil.mapMediaItem(child))
        } catch (e: Exception) {
            null
        }
    }
}
