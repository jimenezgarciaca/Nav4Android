package com.eddyizm.tempus.service

import androidx.media3.common.MediaItem
import com.eddyizm.tempus.repository.QueueRepository
import com.eddyizm.tempus.util.MappingUtil

/**
 * Última cola de canciones del reproductor. Una radio por internet ocupa la lista de Media3
 * entera, así que el servicio guarda aquí la cola que había para volver a ella y para conservar
 * lo añadido a mano si se empieza otro origen mientras suena la radio. Vive en memoria; si el
 * proceso muere, la cola se recupera de la base de datos, que mientras suena una radio refleja
 * esta copia (QueueMirror). Se usa solo desde el hilo principal.
 */
object RadioQueueHolder {
    class Snapshot(val items: List<MediaItem>, val index: Int, val positionMs: Long)

    @JvmStatic
    var snapshot: Snapshot? = null
        private set

    @JvmStatic
    fun update(items: List<MediaItem>, index: Int, positionMs: Long) {
        snapshot = if (items.isEmpty()) null else Snapshot(items, index.coerceIn(0, items.size - 1), positionMs)
    }

    @JvmStatic
    fun updatePosition(index: Int, positionMs: Long) {
        val current = snapshot ?: return
        if (index in current.items.indices) snapshot = Snapshot(current.items, index, positionMs)
    }

    /**
     * "Reproducir a continuación" o "Añadir a la cola" con una radio sonando: se añade a la cola
     * de canciones guardada y a su copia en la base de datos, que es lo que muestra la pantalla.
     */
    @JvmStatic
    fun addManual(items: List<MediaItem>, playNext: Boolean) {
        val tagged = QueueSections.tagManual(items)
        val base = snapshot ?: loadFromDatabase()
        val updated = if (base == null) {
            // No había cola de canciones: lo añadido pasa a serlo.
            Snapshot(tagged, 0, 0L)
        } else {
            val list = base.items.toMutableList()
            val index = if (playNext) base.index + 1 else
                QueueSections.addToQueueIndex(list, base.index) { QueueSections.kindOf(it) }
            list.addAll(index.coerceIn(0, list.size), tagged)
            Snapshot(list, base.index, base.positionMs)
        }
        snapshot = updated
        QueueRepository().replaceFromPlayer(updated.items)
    }

    @JvmStatic
    fun clear() {
        snapshot = null
    }

    // Tras reiniciarse el proceso con una radio sonando, la copia en memoria se ha perdido.
    private fun loadFromDatabase(): Snapshot? {
        val repository = QueueRepository()
        val items = QueueSections.mapStoredRows(repository.queueRows)
        if (items.isEmpty()) return null
        val lastPlayed = try {
            repository.lastPlayedMedia
        } catch (_: Exception) {
            null
        }
        val index = lastPlayed?.let { MappingUtil.indexOfMediaId(items, it.id) }?.takeIf { it >= 0 } ?: 0
        return Snapshot(items, index, 0L)
    }
}
