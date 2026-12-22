package io.github.jimenezgarciaca.nav4android.subsonic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SubsonicAuthTest {

    private fun client(user: String, token: String, salt: String) = Subsonic(SubsonicPreferences().apply {
        serverUrl = "https://music.example"
        username = user
        setAuthentication(null, token, salt)
    })

    @Test
    fun withAuth_replacesStoredCredentialsWithCurrentOnes() {
        val saved = "https://music.example/rest/download?u=old&t=oldtoken&s=oldsalt&v=1.16.1&c=Nav4Android&id=42"
        val url = client("ana", "tok", "salt").withAuth(saved)!!
        assertEquals("https://music.example/rest/download?v=1.16.1&c=Nav4Android&id=42&u=ana&s=salt&t=tok", url)
        assertFalse(url.contains("oldtoken"))
    }

    @Test
    fun withAuth_addsCredentialsToAUrlWithoutQueryAndKeepsTheFragment() {
        val url = client("ana b", "tok", "salt").withAuth("https://music.example/rest/stream#x")
        assertEquals("https://music.example/rest/stream?u=ana+b&s=salt&t=tok#x", url)
    }

    @Test
    fun authenticationNeverSendsThePasswordInClear() {
        val preferences = SubsonicPreferences()
        preferences.setAuthentication("secret", null, null)
        assertNull(preferences.authentication!!.password)
        assertNotNull(preferences.authentication!!.token)
        assertNotNull(preferences.authentication!!.salt)
    }
}
