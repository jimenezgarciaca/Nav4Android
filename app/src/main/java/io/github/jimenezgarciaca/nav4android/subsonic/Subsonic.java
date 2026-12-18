package io.github.jimenezgarciaca.nav4android.subsonic;

import io.github.jimenezgarciaca.nav4android.subsonic.api.albumsonglist.AlbumSongListClient;
import io.github.jimenezgarciaca.nav4android.subsonic.api.bookmarks.BookmarksClient;
import io.github.jimenezgarciaca.nav4android.subsonic.api.browsing.BrowsingClient;
import io.github.jimenezgarciaca.nav4android.subsonic.api.internetradio.InternetRadioClient;
import io.github.jimenezgarciaca.nav4android.subsonic.api.mediaannotation.MediaAnnotationClient;
import io.github.jimenezgarciaca.nav4android.subsonic.api.playlist.PlaylistClient;
import io.github.jimenezgarciaca.nav4android.subsonic.api.searching.SearchingClient;
import io.github.jimenezgarciaca.nav4android.subsonic.api.system.SystemClient;
import io.github.jimenezgarciaca.nav4android.subsonic.base.Version;
import io.github.jimenezgarciaca.nav4android.subsonic.utils.StringUtil;
import io.github.jimenezgarciaca.nav4android.util.Util;

import java.util.HashMap;
import java.util.Map;

import retrofit2.Retrofit;

public class Subsonic {
    private static final Version API_MAX_VERSION = Version.of("1.15.0");

    // Orden de los parámetros de autenticación en las direcciones construidas a mano.
    private static final String[] URL_PARAMS = {"u", "p", "s", "t", "v", "c"};
    private static final String[] AUTH_PARAMS = {"u", "p", "s", "t"};

    private final Version apiVersion = API_MAX_VERSION;
    private final SubsonicPreferences preferences;

    private Retrofit retrofit;

    private SystemClient systemClient;
    private BrowsingClient browsingClient;
    private PlaylistClient playlistClient;
    private SearchingClient searchingClient;
    private AlbumSongListClient albumSongListClient;
    private MediaAnnotationClient mediaAnnotationClient;
    private BookmarksClient bookmarksClient;
    private InternetRadioClient internetRadioClient;

    public Subsonic(SubsonicPreferences preferences) {
        this.preferences = preferences;
    }

    public Version getApiVersion() {
        return apiVersion;
    }

    // Un Retrofit por cliente de Subsonic, compartido por todos sus clientes de API.
    public synchronized Retrofit getRetrofit() {
        if (retrofit == null) retrofit = RetrofitClient.create(getUrl());
        return retrofit;
    }

    public SystemClient getSystemClient() {
        if (systemClient == null) {
            systemClient = new SystemClient(this);
        }
        return systemClient;
    }

    public BrowsingClient getBrowsingClient() {
        if (browsingClient == null) {
            browsingClient = new BrowsingClient(this);
        }
        return browsingClient;
    }

    public PlaylistClient getPlaylistClient() {
        if (playlistClient == null) {
            playlistClient = new PlaylistClient(this);
        }
        return playlistClient;
    }

    public SearchingClient getSearchingClient() {
        if (searchingClient == null) {
            searchingClient = new SearchingClient(this);
        }
        return searchingClient;
    }

    public AlbumSongListClient getAlbumSongListClient() {
        if (albumSongListClient == null) {
            albumSongListClient = new AlbumSongListClient(this);
        }
        return albumSongListClient;
    }

    public MediaAnnotationClient getMediaAnnotationClient() {
        if (mediaAnnotationClient == null) {
            mediaAnnotationClient = new MediaAnnotationClient(this);
        }
        return mediaAnnotationClient;
    }

    public BookmarksClient getBookmarksClient() {
        if (bookmarksClient == null) {
            bookmarksClient = new BookmarksClient(this);
        }
        return bookmarksClient;
    }

    public InternetRadioClient getInternetRadioClient() {
        if (internetRadioClient == null) {
            internetRadioClient = new InternetRadioClient(this);
        }
        return internetRadioClient;
    }

    public String getUrl() {
        String url = preferences.getServerUrl() + "/rest/";
        return url.replace("//rest", "/rest");
    }

    /**
     * Dirección de un método con la autenticación en la consulta, para lo que no pasa por Retrofit
     * (carátulas, streaming, descargas). Cada valor va codificado: una contraseña con & # + % o
     * espacios (baja seguridad) rompía la dirección. Quien la amplía debe codificar también sus
     * valores.
     */
    public StringBuilder buildUrl(String method) {
        Map<String, String> params = getParams();
        StringBuilder url = new StringBuilder(getUrl()).append(method);
        char separator = '?';
        for (String name : URL_PARAMS) {
            String value = params.get(name);
            if (value == null) continue;
            url.append(separator).append(name).append('=').append(Util.encode(value));
            separator = '&';
        }
        return url;
    }

    /**
     * [url], de este servidor, con la autenticación de la sesión en lugar de la que llevara. Las
     * descargas se guardan sin credenciales (índice de Media3 y tabla de descargas) y se completan
     * con esto al usarlas, así que un token viejo tampoco se reutiliza.
     */
    public String withAuth(String url) {
        String base = StringUtil.withoutCredentials(url);
        int fragment = base.indexOf('#');
        String tail = fragment < 0 ? "" : base.substring(fragment);
        StringBuilder result = new StringBuilder(fragment < 0 ? base : base.substring(0, fragment));
        Map<String, String> params = getParams();
        char separator = result.indexOf("?") >= 0 ? '&' : '?';
        for (String name : AUTH_PARAMS) {
            String value = params.get(name);
            if (value == null) continue;
            result.append(separator).append(name).append('=').append(Util.encode(value));
            separator = '&';
        }
        return result.append(tail).toString();
    }

    public Map<String, String> getParams() {
        Map<String, String> params = new HashMap<>();
        params.put("u", preferences.getUsername());

        SubsonicPreferences.SubsonicAuthentication auth = preferences.getAuthentication();
        if (auth != null) {
            if (auth.getPassword() != null)
                params.put("p", auth.getPassword());
            if (auth.getSalt() != null)
                params.put("s", auth.getSalt());
            if (auth.getToken() != null)
                params.put("t", auth.getToken());
        }

        params.put("v", getApiVersion().getVersionString());
        params.put("c", preferences.getClientName());
        params.put("f", "json");

        return params;
    }
}
