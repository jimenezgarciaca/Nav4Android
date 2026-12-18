package io.github.jimenezgarciaca.nav4android.subsonic

import io.github.jimenezgarciaca.nav4android.subsonic.api.albumsonglist.AlbumSongListClient
import io.github.jimenezgarciaca.nav4android.subsonic.api.bookmarks.BookmarksClient
import io.github.jimenezgarciaca.nav4android.subsonic.api.browsing.BrowsingClient
import io.github.jimenezgarciaca.nav4android.subsonic.api.internetradio.InternetRadioClient
import io.github.jimenezgarciaca.nav4android.subsonic.api.mediaannotation.MediaAnnotationClient
import io.github.jimenezgarciaca.nav4android.subsonic.api.playlist.PlaylistClient
import io.github.jimenezgarciaca.nav4android.subsonic.api.searching.SearchingClient
import io.github.jimenezgarciaca.nav4android.subsonic.api.system.SystemClient
import io.github.jimenezgarciaca.nav4android.subsonic.base.Version
import io.github.jimenezgarciaca.nav4android.subsonic.utils.StringUtil
import io.github.jimenezgarciaca.nav4android.util.Util
import retrofit2.Retrofit

class Subsonic(private val preferences: SubsonicPreferences) {

    val apiVersion: Version = API_MAX_VERSION

    // Un Retrofit por cliente de Subsonic, compartido por todos sus clientes de API.
    val retrofit: Retrofit by lazy { RetrofitClient.create(url) }

    val systemClient: SystemClient by lazy { SystemClient(this) }
    val browsingClient: BrowsingClient by lazy { BrowsingClient(this) }
    val playlistClient: PlaylistClient by lazy { PlaylistClient(this) }
    val searchingClient: SearchingClient by lazy { SearchingClient(this) }
    val albumSongListClient: AlbumSongListClient by lazy { AlbumSongListClient(this) }
    val mediaAnnotationClient: MediaAnnotationClient by lazy { MediaAnnotationClient(this) }
    val bookmarksClient: BookmarksClient by lazy { BookmarksClient(this) }
    val internetRadioClient: InternetRadioClient by lazy { InternetRadioClient(this) }

    val url: String
        get() = (preferences.serverUrl + "/rest/").replace("//rest", "/rest")

    /**
     * Dirección de un método con la autenticación en la consulta, para lo que no pasa por Retrofit
     * (carátulas, streaming, descargas). Cada valor va codificado: una contraseña con & # + % o
     * espacios (baja seguridad) rompía la dirección. Quien la amplía debe codificar también sus
     * valores.
     */
    fun buildUrl(method: String?): StringBuilder {
        val params = params
        val url = StringBuilder(url).append(method)
        var separator = '?'
        for (name in URL_PARAMS) {
            val value = params[name] ?: continue
            url.append(separator).append(name).append('=').append(Util.encode(value))
            separator = '&'
        }
        return url
    }

    /**
     * [url], de este servidor, con la autenticación de la sesión en lugar de la que llevara. Las
     * descargas se guardan sin credenciales (índice de Media3 y tabla de descargas) y se completan
     * con esto al usarlas, así que un token viejo tampoco se reutiliza.
     */
    fun withAuth(url: String?): String? {
        val base = StringUtil.withoutCredentials(url) ?: return null
        val fragment = base.indexOf('#')
        val tail = if (fragment < 0) "" else base.substring(fragment)
        val result = StringBuilder(if (fragment < 0) base else base.substring(0, fragment))
        val params = params
        var separator = if (result.indexOf("?") >= 0) '&' else '?'
        for (name in AUTH_PARAMS) {
            val value = params[name] ?: continue
            result.append(separator).append(name).append('=').append(Util.encode(value))
            separator = '&'
        }
        return result.append(tail).toString()
    }

    val params: Map<String, String>
        get() {
            val params = HashMap<String, String>()
            preferences.username?.let { params["u"] = it }
            preferences.authentication?.let { auth ->
                auth.password?.let { params["p"] = it }
                auth.salt?.let { params["s"] = it }
                auth.token?.let { params["t"] = it }
            }
            params["v"] = apiVersion.versionString
            params["c"] = preferences.clientName
            params["f"] = "json"
            return params
        }

    private companion object {
        val API_MAX_VERSION: Version = Version.of("1.15.0")

        // Orden de los parámetros de autenticación en las direcciones construidas a mano.
        val URL_PARAMS = arrayOf("u", "p", "s", "t", "v", "c")
        val AUTH_PARAMS = arrayOf("u", "p", "s", "t")
    }
}
