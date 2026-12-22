package io.github.jimenezgarciaca.nav4android.subsonic.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StringUtilTest {
    private val cover = "https://music.example.com/rest/getCoverArt?u=bob&s=abc&t=def&v=1.15.0&c=Nav4Android&size=300&id=al-1"

    // El token y la sal cambian en cada inicio de sesión; la clave de caché no debe depender de ellos.
    @Test
    fun withoutCredentialsKeepsEverythingElse() {
        assertEquals("https://music.example.com/rest/getCoverArt?v=1.15.0&c=Nav4Android&size=300&id=al-1",
            StringUtil.withoutCredentials(cover))
    }

    @Test
    fun withoutCredentialsDropsAnEmptyQueryAndKeepsTheFragment() {
        assertEquals("https://h/rest/x", StringUtil.withoutCredentials("https://h/rest/x?u=a&p=b"))
        assertEquals("https://h/rest/x?id=1#f", StringUtil.withoutCredentials("https://h/rest/x?p=b&id=1#f"))
        assertEquals("https://h/a.jpg", StringUtil.withoutCredentials("https://h/a.jpg"))
        assertNull(StringUtil.withoutCredentials(null))
    }

    // Solo cuentan los nombres exactos: "sub" o "size" no son credenciales.
    @Test
    fun redactCredentialsHidesOnlyTheCredentialValues() {
        assertEquals("--> GET https://h/rest/stream?u=***&p=***&id=1&sub=2&size=3 http/1.1",
            StringUtil.redactCredentials("--> GET https://h/rest/stream?u=a%20b&p=x%26y&id=1&sub=2&size=3 http/1.1"))
        assertEquals("https://music.example.com/rest/getCoverArt?u=***&s=***&t=***&v=1.15.0&c=Nav4Android&size=300&id=al-1",
            StringUtil.redactCredentials(cover))
        assertNull(StringUtil.redactCredentials(null))
    }
}
