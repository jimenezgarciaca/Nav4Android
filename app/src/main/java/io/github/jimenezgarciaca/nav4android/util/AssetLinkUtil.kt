package io.github.jimenezgarciaca.nav4android.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import io.github.jimenezgarciaca.nav4android.R

/** Enlaces internos a canciones, álbumes, artistas, listas, géneros y años (tempo://asset/tipo/id). */
object AssetLinkUtil {
    const val SCHEME = "tempo"
    const val HOST_ASSET = "asset"
    const val TYPE_SONG = "song"
    const val TYPE_ALBUM = "album"
    const val TYPE_ARTIST = "artist"
    const val TYPE_PLAYLIST = "playlist"
    const val TYPE_GENRE = "genre"
    const val TYPE_YEAR = "year"

    private val TYPES = setOf(TYPE_SONG, TYPE_ALBUM, TYPE_ARTIST, TYPE_PLAYLIST, TYPE_GENRE, TYPE_YEAR)

    class AssetLink internal constructor(@JvmField val type: String, @JvmField val id: String, @JvmField val uri: Uri)

    @JvmStatic
    fun parse(uri: Uri?): AssetLink? {
        uri ?: return null
        if (!SCHEME.equals(uri.scheme, ignoreCase = true) || !HOST_ASSET.equals(uri.host, ignoreCase = true)) return null
        val segments = uri.pathSegments
        if (segments.size < 2) return null
        val type = segments[0]
        val id = segments[1]
        if (type.isNullOrEmpty() || id.isNullOrEmpty() || !isSupportedType(type)) return null
        return AssetLink(type, id, uri)
    }

    @JvmStatic
    fun isSupportedType(type: String?): Boolean = type in TYPES

    @JvmStatic
    fun buildUri(type: String, id: String): Uri =
        Uri.Builder().scheme(SCHEME).authority(HOST_ASSET).appendPath(type).appendPath(id).build()

    @JvmStatic
    fun buildLink(type: String?, id: String?): String? {
        if (type.isNullOrEmpty() || id.isNullOrEmpty() || !isSupportedType(type)) return null
        return buildUri(type, id).toString()
    }

    @JvmStatic
    fun buildAssetLink(type: String?, id: String?): AssetLink? = parseLinkString(buildLink(type, id))

    @JvmStatic
    fun parseLinkString(link: String?): AssetLink? = if (link.isNullOrEmpty()) null else parse(Uri.parse(link))

    @JvmStatic
    fun copyToClipboard(context: Context, assetLink: AssetLink) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.asset_link_clipboard_label), assetLink.uri.toString()))
    }
}
