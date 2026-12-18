package io.github.jimenezgarciaca.nav4android.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RadioCoverArtDownloaderTest {

    @Test
    public void safeIdsKeepTheirName() {
        assertEquals("local_0f8fad5b-d9cb-469f-a165-70867728950e",
                RadioCoverArtDownloader.coverFileName("local_0f8fad5b-d9cb-469f-a165-70867728950e"));
        assertEquals("ra-42", RadioCoverArtDownloader.coverFileName("ra-42"));
    }

    @Test
    public void pathLikeIdsBecomeAHash() {
        for (String id : new String[]{"../shared_prefs/x.xml", "..", "a/b", "a\\b", "x.y", "", null}) {
            String name = RadioCoverArtDownloader.coverFileName(id);
            assertTrue(name, name.matches("h_[0-9a-f]{64}"));
            assertFalse(name, name.contains("/") || name.contains(".."));
        }
    }

    @Test
    public void hashIsStable() {
        assertEquals(RadioCoverArtDownloader.coverFileName("../x"), RadioCoverArtDownloader.coverFileName("../x"));
    }
}
