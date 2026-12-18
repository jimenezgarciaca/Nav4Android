package io.github.jimenezgarciaca.nav4android.subsonic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SubsonicAuthTest {

    private static Subsonic client(String user, String token, String salt) {
        SubsonicPreferences preferences = new SubsonicPreferences();
        preferences.setServerUrl("https://music.example");
        preferences.setUsername(user);
        preferences.setAuthentication(null, token, salt);
        return new Subsonic(preferences);
    }

    @Test
    public void withAuth_replacesStoredCredentialsWithCurrentOnes() {
        String saved = "https://music.example/rest/download?u=old&t=oldtoken&s=oldsalt&v=1.16.1&c=Nav4Android&id=42";
        String url = client("ana", "tok", "salt").withAuth(saved);
        assertEquals("https://music.example/rest/download?v=1.16.1&c=Nav4Android&id=42&u=ana&s=salt&t=tok", url);
        assertFalse(url.contains("oldtoken"));
    }

    @Test
    public void withAuth_addsCredentialsToAUrlWithoutQueryAndKeepsTheFragment() {
        String url = client("ana b", "tok", "salt").withAuth("https://music.example/rest/stream#x");
        assertEquals("https://music.example/rest/stream?u=ana+b&s=salt&t=tok#x", url);
    }

    @Test
    public void authenticationNeverSendsThePasswordInClear() {
        SubsonicPreferences preferences = new SubsonicPreferences();
        preferences.setAuthentication("secret", null, null);
        assertEquals(null, preferences.getAuthentication().getPassword());
        assertTrue(preferences.getAuthentication().getToken() != null);
        assertTrue(preferences.getAuthentication().getSalt() != null);
    }
}
