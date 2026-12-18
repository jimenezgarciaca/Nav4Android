package io.github.jimenezgarciaca.nav4android.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Fija las correcciones de seguridad del proveedor de carátulas (revisión del 16 nov 2026). */
class ArtworkIdsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun rejectsEmptyAndPathLikeIds() {
        listOf(null, "", "a/b", "rl_..", "rl_../shared_prefs/x.xml", "..", "ir_x/y").forEach {
            assertFalse(it.toString(), ArtworkIds.isAcceptable(it))
        }
        listOf("al-123", "rl_local_0f8f", "ir_aHR0cA.c2ln").forEach {
            assertTrue(it, ArtworkIds.isAcceptable(it))
        }
    }

    @Test
    fun isInsideRejectsTraversalAndSiblings() {
        val dir = tmp.newFolder("radio_covers")
        val sibling = tmp.newFolder("radio_covers_other")
        assertTrue(ArtworkIds.isInside(File(dir, "abc"), dir))
        assertFalse(ArtworkIds.isInside(File(dir, "../shared_prefs/p.xml"), dir))
        assertFalse(ArtworkIds.isInside(File(sibling, "abc"), dir))
        assertFalse(ArtworkIds.isInside(dir, dir))
    }

    @Test
    fun signatureMustMatchTheValue() {
        val sign: (String) -> String = { "sig-" + it.reversed() }
        val (value, signature) = ArtworkIds.split("aHR0cHM6Ly9l.sig-l9yL6MHc0RHa")!!
        assertEquals("aHR0cHM6Ly9l", value)
        assertTrue(ArtworkIds.hasValidSignature(value, signature, sign))
        assertFalse(ArtworkIds.hasValidSignature(value + "x", signature, sign))
        assertFalse(ArtworkIds.hasValidSignature(value, signature + "x", sign))
        assertFalse(ArtworkIds.hasValidSignature(value, "", sign))
    }

    @Test
    fun idsWithoutSignatureAreRejected() {
        assertNull(ArtworkIds.split("aHR0cHM6Ly9l"))
        assertNull(ArtworkIds.split(".firma"))
    }

    @Test
    fun onlyHttpImageUrlsAreAllowedForRadioCovers() {
        assertTrue(ArtworkIds.isAllowedRadioUrl("https://radio.example.com/logo.png"))
        assertTrue(ArtworkIds.isAllowedRadioUrl("HTTP://radio.example.com/logo.JPG?x=1"))
        assertFalse(ArtworkIds.isAllowedRadioUrl("file:///data/data/x/logo.png"))
        assertFalse(ArtworkIds.isAllowedRadioUrl("content://other.provider/logo.png"))
        assertFalse(ArtworkIds.isAllowedRadioUrl("http://192.0.2.1/config#.jpg"))
        assertFalse(ArtworkIds.isAllowedRadioUrl("https://radio.example.com/page.html"))
        assertFalse(ArtworkIds.isAllowedRadioUrl("logo.png"))
    }
}
