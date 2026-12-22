package io.github.jimenezgarciaca.nav4android.util

import android.net.NetworkCapabilities
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class MusicUtilTest {

    @Test
    fun audioFormatLabel_mapsKnownMimeTypes() {
        assertEquals("flac", MusicUtil.audioFormatLabel("audio/flac"))
        assertEquals("opus", MusicUtil.audioFormatLabel("audio/opus"))
        assertEquals("vorbis", MusicUtil.audioFormatLabel("audio/vorbis"))
        assertEquals("aac", MusicUtil.audioFormatLabel("audio/mp4a-latm"))
        assertEquals("aac", MusicUtil.audioFormatLabel("audio/aac"))
        assertEquals("mp3", MusicUtil.audioFormatLabel("audio/mpeg"))
        assertEquals("alac", MusicUtil.audioFormatLabel("audio/alac"))
        assertEquals("ogg", MusicUtil.audioFormatLabel("audio/ogg"))
    }

    // eac3 debe ir antes que ac3; si no, "audio/eac3" acabaría en "ac3".
    @Test
    fun audioFormatLabel_disambiguatesEac3FromAc3() {
        assertEquals("eac3", MusicUtil.audioFormatLabel("audio/eac3"))
        assertEquals("ac3", MusicUtil.audioFormatLabel("audio/ac3"))
    }

    @Test
    fun audioFormatLabel_treatsRawAndWavAsWav() {
        assertEquals("wav", MusicUtil.audioFormatLabel("audio/raw"))
        assertEquals("wav", MusicUtil.audioFormatLabel("audio/wav"))
    }

    @Test
    fun audioFormatLabel_isCaseInsensitive() {
        assertEquals("flac", MusicUtil.audioFormatLabel("AUDIO/FLAC"))
    }

    @Test
    fun audioFormatLabel_fallsBackToSubtypeForUnknownMime() {
        assertEquals("xyz", MusicUtil.audioFormatLabel("audio/xyz"))
    }

    @Test
    fun audioFormatLabel_returnsNullForNull() {
        assertNull(MusicUtil.audioFormatLabel(null))
    }

    @Test
    fun isTranscodedFormat_sameCodecIsNotTranscoded() {
        assertFalse(MusicUtil.isTranscodedFormat("flac", "flac"))
        assertFalse(MusicUtil.isTranscodedFormat("FLAC", "flac"))
    }

    @Test
    fun isTranscodedFormat_containerCodecIsNotTranscoded() {
        assertFalse(MusicUtil.isTranscodedFormat("aac", "m4a"))
        assertFalse(MusicUtil.isTranscodedFormat("alac", "m4a"))
        assertFalse(MusicUtil.isTranscodedFormat("vorbis", "ogg"))
        assertFalse(MusicUtil.isTranscodedFormat("opus", "oga"))
    }

    @Test
    fun isTranscodedFormat_differentCodecIsTranscoded() {
        assertTrue(MusicUtil.isTranscodedFormat("mp3", "flac"))
        assertTrue(MusicUtil.isTranscodedFormat("mp3", "m4a"))
        assertTrue(MusicUtil.isTranscodedFormat("opus", "flac"))
    }

    @Test
    fun isTranscodedFormat_missingSuffixIsNotTranscoded() {
        assertFalse(MusicUtil.isTranscodedFormat("flac", null))
        assertFalse(MusicUtil.isTranscodedFormat("flac", ""))
    }

    @Test
    fun transportOf_readsWifiAndCellular() {
        val wifi = mock(NetworkCapabilities::class.java)
        `when`(wifi.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)).thenReturn(true)
        assertEquals(NetworkCapabilities.TRANSPORT_WIFI, MusicUtil.transportOf(wifi))

        val cellular = mock(NetworkCapabilities::class.java)
        `when`(cellular.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)).thenReturn(true)
        assertEquals(NetworkCapabilities.TRANSPORT_CELLULAR, MusicUtil.transportOf(cellular))
    }

    // Incidencia 198: una VPN no da ningún transporte mientras cambia la red por defecto.
    @Test
    fun transportOf_doesNotTreatAnUnknownTransportAsWifi() {
        val transport = MusicUtil.transportOf(mock(NetworkCapabilities::class.java))
        assertNotEquals(NetworkCapabilities.TRANSPORT_WIFI, transport)
        assertNotEquals(NetworkCapabilities.TRANSPORT_CELLULAR, transport)
    }

    @Test
    fun transportOf_treatsNoCapabilitiesAsNoTransport() {
        val transport = MusicUtil.transportOf(null)
        assertNotEquals(NetworkCapabilities.TRANSPORT_WIFI, transport)
        assertNotEquals(NetworkCapabilities.TRANSPORT_CELLULAR, transport)
    }

    private fun extrasWith(path: String?, suffix: String?): Bundle = mock(Bundle::class.java).also {
        `when`(it.getString("path")).thenReturn(path)
        `when`(it.getString("suffix")).thenReturn(suffix)
    }

    // En una descarga convertida el sufijo pasa a ser el del formato de descarga; la ruta no cambia.
    @Test
    fun sourceSuffix_readsTheExtensionOffThePath() {
        assertEquals("flac", MusicUtil.sourceSuffix(extrasWith("Artist/Album/05 track.flac", "opus")))
    }

    // Un punto en una carpeta no es una extensión, ni tampoco uno al final.
    @Test
    fun sourceSuffix_fallsBackToTheSuffixWhenThePathHasNoExtension() {
        assertEquals("opus", MusicUtil.sourceSuffix(extrasWith("Artist/Album.Deluxe/05 track", "opus")))
        assertEquals("opus", MusicUtil.sourceSuffix(extrasWith("D:\\Music\\Album.Deluxe\\05 track", "opus")))
        assertEquals("opus", MusicUtil.sourceSuffix(extrasWith("Artist/Album/05 track.", "opus")))
        assertEquals("opus", MusicUtil.sourceSuffix(extrasWith("track", "opus")))
        assertEquals("opus", MusicUtil.sourceSuffix(extrasWith(null, "opus")))
    }

    @Test
    fun sourceSuffix_isNullWhenNothingIsKnown() {
        assertNull(MusicUtil.sourceSuffix(null))
        assertNull(MusicUtil.sourceSuffix(extrasWith(null, null)))
    }

    @Test
    fun isImageUrl_ignoresQueryAndFragment() {
        assertTrue(MusicUtil.isImageUrl("https://radio.example/logo.png"))
        assertTrue(MusicUtil.isImageUrl("https://radio.example/logo.JPG?size=300"))
        // El fragmento no se envía al servidor: no puede hacer pasar por imagen otra dirección.
        assertFalse(MusicUtil.isImageUrl("http://192.0.2.1/config#.jpg"))
        assertFalse(MusicUtil.isImageUrl("http://192.0.2.1/config?x=1#.png"))
        assertFalse(MusicUtil.isImageUrl("https://radio.example/"))
    }
}
