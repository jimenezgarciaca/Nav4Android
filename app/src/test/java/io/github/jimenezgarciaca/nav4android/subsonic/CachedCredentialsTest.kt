package io.github.jimenezgarciaca.nav4android.subsonic

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CachedCredentialsTest {
    private val url = "https://music.example/rest/getAlbum?u=ana&s=salt&t=tok&v=1.16.1&c=Nav4Android&id=42&size=3".toHttpUrl()

    @Test
    fun strip_removesOnlyCredentials() {
        val (stripped, _) = CachedCredentials.strip(url)!!
        assertEquals("https://music.example/rest/getAlbum?v=1.16.1&c=Nav4Android&id=42&size=3", stripped.toString())
    }

    @Test
    fun restore_putsTheSameCredentialsBack() {
        val (stripped, stash) = CachedCredentials.strip(url)!!
        val restored = CachedCredentials.restore(stripped, stash)
        assertEquals("ana", restored.queryParameter("u"))
        assertEquals("salt", restored.queryParameter("s"))
        assertEquals("tok", restored.queryParameter("t"))
        assertEquals("42", restored.queryParameter("id"))
        assertNull(restored.queryParameter("p"))
    }

    @Test
    fun strip_leavesAUrlWithoutCredentialsAlone() {
        assertNull(CachedCredentials.strip("https://music.example/rest/ping?v=1&id=1".toHttpUrl()))
    }

    // "sub" o "size" no son credenciales.
    @Test
    fun strip_matchesExactNamesOnly() {
        val (stripped, stash) = CachedCredentials.strip("https://h/rest/x?sub=1&size=2&p=secret".toHttpUrl())!!
        assertEquals("https://h/rest/x?sub=1&size=2", stripped.toString())
        assertEquals(listOf("p" to "secret"), stash.params)
    }
}
