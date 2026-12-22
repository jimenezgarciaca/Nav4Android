package io.github.jimenezgarciaca.nav4android.util

import androidx.media3.common.C
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataDurationMediaSourceTest {
    private val oneMinuteUs = 60_000_000L

    @Test
    fun fillsWhenARealTimelineReportsNoDuration() {
        // El caso para el que existe: una conversión del servidor enviada sin Content-Length.
        assertTrue(MetadataDurationMediaSource.shouldFill(C.TIME_UNSET, false, oneMinuteUs))
    }

    @Test
    fun ignoresThePlaceholderTimeline() {
        // Toda fuente progresiva publica esta primero; rellenarla aplicaría un momento la duración de
        // los metadatos también a la reproducción directa, ficheros locales y descargas.
        assertFalse(MetadataDurationMediaSource.shouldFill(C.TIME_UNSET, true, oneMinuteUs))
    }

    @Test
    fun leavesADurationTheStreamKnowsAlone() {
        assertFalse(MetadataDurationMediaSource.shouldFill(oneMinuteUs, false, oneMinuteUs))
    }

    @Test
    fun doesNothingWithoutAMetadataDuration() {
        // Las emisoras no tienen duración en sus metadatos y deben seguir sin fin.
        assertFalse(MetadataDurationMediaSource.shouldFill(C.TIME_UNSET, false, C.TIME_UNSET))
    }

    @Test
    fun doesNothingWhenNeitherSideKnows() {
        assertFalse(MetadataDurationMediaSource.shouldFill(C.TIME_UNSET, true, C.TIME_UNSET))
    }
}
