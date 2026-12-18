package io.github.jimenezgarciaca.nav4android.service

import io.github.jimenezgarciaca.nav4android.service.QueueSections.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Lógica de la cola en tres partes con elementos de prueba: "m…" es añadido a mano pendiente,
 * "p…" añadido a mano que ya sonó y "c<n>" es del origen, en la posición n.
 */
class QueueSectionsTest {
    private val kind: (String) -> Kind = {
        when {
            it.startsWith("m") -> Kind.MANUAL
            it.startsWith("p") -> Kind.PLAYED
            else -> Kind.CONTEXT
        }
    }
    private val ctxPos: (String) -> Int = { it.removePrefix("c").toIntOrNull() ?: -1 }

    private fun applyMoves(items: List<String>, moves: List<Pair<Int, Int>>): List<String> {
        val list = items.toMutableList()
        moves.forEach { (from, to) -> list.add(to, list.removeAt(from)) }
        return list
    }

    @Test
    fun addToQueueGoesAfterTheManualBlock() {
        val items = listOf("c0", "c1", "m1", "m2", "c2", "c3")
        assertEquals(4, QueueSections.addToQueueIndex(items, 1, kind))
        assertEquals(2, QueueSections.addToQueueIndex(listOf("c0", "c1", "c2"), 1, kind))
        assertEquals(3, QueueSections.addToQueueIndex(listOf("c0", "c1", "c2"), -1, kind))
    }

    @Test
    fun newContextKeepsPendingManualItems() {
        val manual = QueueSections.pendingManual(listOf("p0", "c0", "m1", "m2", "c1"), 1, kind)
        assertEquals(listOf("m1", "m2"), manual)

        val (arranged, start) = QueueSections.arrangeNewContext(
            listOf("c0", "c1", "c2", "c3"), 2, manual, shuffle = false
        )
        assertEquals(listOf("c0", "c1", "c2", "m1", "m2", "c3"), arranged)
        assertEquals(2, start)
    }

    @Test
    fun newContextWithShufflePutsTheChosenFirst() {
        val (arranged, start) = QueueSections.arrangeNewContext(
            listOf("c0", "c1", "c2", "c3", "c4"), 3, listOf("m1"), shuffle = true, random = Random(7)
        )
        assertEquals(0, start)
        assertEquals("c3", arranged[0])
        assertEquals("m1", arranged[1])
        assertEquals(setOf("c0", "c1", "c2", "c4"), arranged.drop(2).toSet())
        assertEquals(6, arranged.size)
    }

    @Test
    fun previousKeepsTheManualBlockRightAfterTheCurrent() {
        // Sonaba c1 con m1 y m2 detrás; "anterior" lleva a c0.
        val items = listOf("c0", "c1", "m1", "m2", "c2")
        val result = applyMoves(items, QueueSections.normalizeMoves(items, 0, kind))
        assertEquals(listOf("c0", "m1", "m2", "c1", "c2"), result)
    }

    @Test
    fun jumpingAheadBringsTheManualBlockAlong() {
        // Con m1 y m2 pendientes se salta a c2.
        val items = listOf("c0", "m1", "m2", "c1", "c2", "c3")
        val result = applyMoves(items, QueueSections.normalizeMoves(items, 4, kind))
        assertEquals(listOf("c0", "c1", "c2", "m1", "m2", "c3"), result)
        // Ya en orden: sin movimientos. Lo que ya sonó a mano no se mueve.
        assertTrue(QueueSections.normalizeMoves(listOf("p0", "c0", "m1", "c1"), 1, kind).isEmpty())
    }

    @Test
    fun shuffleOnKeepsCurrentAndPendingManualInFront() {
        val items = listOf("c0", "p9", "c1", "c2", "m1", "m2", "c3", "c4", "c5")
        val shuffled = QueueSections.shuffleOn(items, 3, kind, Random(3))
        assertEquals(listOf("c2", "m1", "m2"), shuffled.take(3))
        assertEquals(setOf("c0", "c1", "c3", "c4", "c5"), shuffled.drop(3).toSet())
        assertEquals(8, shuffled.size)
    }

    @Test
    fun shuffleOffRestoresTheOriginalOrderAroundTheCurrent() {
        val items = listOf("c3", "m1", "c5", "c0", "c4", "c1", "c2")
        val (restored, current) = QueueSections.shuffleOff(items, 0, kind, ctxPos)
        assertEquals(listOf("c0", "c1", "c2", "c3", "m1", "c4", "c5"), restored)
        assertEquals(3, current)
    }

    @Test
    fun shuffleOffWithAManualCurrentDoesNotReplayTheLastContextSong() {
        // Suena m (a mano) tras c2 y c4; c4 ya sonó y no debe volver detrás.
        val items = listOf("c2", "c4", "m", "c0", "c3", "c1")
        val (restored, current) = QueueSections.shuffleOff(items, 2, kind, ctxPos)
        assertEquals(listOf("c0", "c1", "c2", "c3", "c4", "m"), restored)
        assertEquals(5, current)
    }

    @Test
    fun shuffleRoundTripKeepsEveryContextItem() {
        val items = listOf("c0", "c1", "c2", "c3", "m1", "c4", "c5", "c6")
        val shuffled = QueueSections.shuffleOn(items, 3, kind, Random(11))
        val (restored, current) = QueueSections.shuffleOff(shuffled, 0, kind, ctxPos)
        assertEquals(items, restored)
        assertEquals(3, current)
    }

    @Test
    fun movingIntoTheManualBlockMakesTheItemManual() {
        // c9 se ha soltado entre m1 y m2.
        assertTrue(QueueSections.manualAfterMove(listOf("c0", "m1", "c9", "m2", "c1"), 0, 2, false, kind))
        // Justo detrás del bloque sigue siendo del origen...
        assertFalse(QueueSections.manualAfterMove(listOf("c0", "m1", "m2", "c9", "c1"), 0, 3, false, kind))
        // ...pero un elemento a mano que se suelta ahí sigue siendo a mano.
        assertTrue(QueueSections.manualAfterMove(listOf("c0", "m2", "m1", "c1"), 0, 2, true, kind))
        // Un elemento a mano llevado al fondo pasa al origen.
        assertFalse(QueueSections.manualAfterMove(listOf("c0", "m2", "c1", "m1", "c2"), 0, 3, true, kind))
        // Sin bloque a mano, un elemento del origen detrás del actual sigue en el origen.
        assertFalse(QueueSections.manualAfterMove(listOf("c0", "c9", "c1"), 0, 1, false, kind))
    }
}
