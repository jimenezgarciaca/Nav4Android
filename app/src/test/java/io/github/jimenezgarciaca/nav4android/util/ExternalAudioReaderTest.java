package io.github.jimenezgarciaca.nav4android.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;

import org.junit.Test;

/** Nombres de la carpeta propia: el escritor y el lector tienen que llegar a la misma clave. */
public class ExternalAudioReaderTest {

    @Test
    public void baseNameJoinsArtistTitleAndAlbum() {
        assertEquals("Artist - Song (Album)", ExternalAudioReader.baseName(song("1", "Song", "Artist", "Album")));
        assertEquals("Song", ExternalAudioReader.baseName(song("1", "Song", null, null)));
    }

    @Test
    public void baseNameFallsBackToTheIdWithoutATitle() {
        assertEquals("Artist - 42", ExternalAudioReader.baseName(song("42", null, "Artist", "")));
    }

    @Test
    public void twoSongsWithTheSameNameGetDifferentKeysOnlyWithTheId() {
        String base = ExternalAudioReader.baseName(song("1", "Intro", "Band", "Live"));

        assertNotEquals(
                ExternalAudioReader.normalizeForComparison(ExternalAudioReader.withId(base, "1")),
                ExternalAudioReader.normalizeForComparison(ExternalAudioReader.withId(base, "2")));
        assertEquals(
                ExternalAudioReader.normalizeForComparison(base),
                ExternalAudioReader.normalizeForComparison(ExternalAudioReader.baseName(song("2", "Intro", "Band", "Live"))));
    }

    @Test
    public void theFileNameReadsBackAsTheSameKey() {
        // El escritor guarda sanitizeFileName(nombre); el lector normaliza el nombre del fichero.
        String name = ExternalAudioReader.withId("Ártist: A/B - Söng?  (Album)", "aB3");

        assertEquals(
                ExternalAudioReader.normalizeForComparison(name),
                ExternalAudioReader.normalizeForComparison(ExternalAudioReader.sanitizeFileName(name)));
        assertEquals("artist_ a_b - song_ (album) [ab3]", ExternalAudioReader.normalizeForComparison(name));
    }

    private static Child song(String id, String title, String artist, String album) {
        Child child = new Child(id);
        child.setTitle(title);
        child.setArtist(artist);
        child.setAlbum(album);
        return child;
    }
}
