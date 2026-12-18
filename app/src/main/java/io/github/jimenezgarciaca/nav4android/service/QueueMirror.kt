package io.github.jimenezgarciaca.nav4android.service

import android.os.Handler
import androidx.media3.common.Player
import io.github.jimenezgarciaca.nav4android.repository.QueueRepository

/**
 * Copia la lista del reproductor en la tabla queue. El servicio es el único que escribe la
 * cola: la pantalla de cola y la restauración al arrancar leen esta copia, que así no se separa
 * de lo que suena.
 *
 * Mientras suena una radio escribe la cola de canciones guardada (RadioQueueHolder), no la emisora.
 */
class QueueMirror(private val player: Player, private val handler: Handler) {
    private var hadItems = false
    private var pending = false
    private val writeRunnable = Runnable { write() }

    fun schedule() {
        handler.removeCallbacks(writeRunnable)
        pending = true
        handler.postDelayed(writeRunnable, WRITE_DELAY_MS)
    }

    /** Escribe ya lo pendiente (al destruirse el servicio, antes de liberar el reproductor). */
    fun flush() {
        if (!pending) return
        handler.removeCallbacks(writeRunnable)
        write()
    }

    /** Para una cola recién restaurada desde la base de datos: no hace falta volver a escribirla. */
    fun markRestored() {
        hadItems = player.mediaItemCount > 0
    }

    private fun write() {
        pending = false
        val items = QueueSections.itemsOf(player)
        if (items.any { QueueSections.isRadio(it) }) {
            // Con una radio, la copia es la cola de canciones guardada. Así no se pierde un
            // cambio de la cola hecho justo antes de poner la emisora.
            RadioQueueHolder.snapshot?.let { QueueRepository().replaceFromPlayer(it.items) }
            return
        }
        // Una lista vacía solo se escribe si antes había algo (se ha vaciado la cola); así no
        // se borra la copia guardada mientras el servicio arranca y aún no ha restaurado.
        if (items.isEmpty() && !hadItems) return
        hadItems = items.isNotEmpty()
        QueueRepository().replaceFromPlayer(items)
    }

    companion object {
        private const val WRITE_DELAY_MS = 400L
    }
}
