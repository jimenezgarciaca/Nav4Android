package com.eddyizm.tempus.service

import androidx.media3.common.MediaItem

/**
 * Última cola de canciones del reproductor. Una radio por internet ocupa la lista de Media3
 * entera, así que el servicio guarda aquí la cola que había para volver a ella y para conservar
 * lo añadido a mano si se empieza otro origen mientras suena la radio. Vive en memoria; si el
 * proceso muere, la cola se recupera de la base de datos, que no se toca mientras suena una radio.
 * Se usa solo desde el hilo principal.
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

    @JvmStatic
    fun clear() {
        snapshot = null
    }
}
