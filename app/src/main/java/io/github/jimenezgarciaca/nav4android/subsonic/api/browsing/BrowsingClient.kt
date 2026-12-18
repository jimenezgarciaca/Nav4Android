package io.github.jimenezgarciaca.nav4android.subsonic.api.browsing

import android.util.Log
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.util.Preferences
import retrofit2.Call

class BrowsingClient(private val subsonic: Subsonic) {
    private val browsingService: BrowsingService = subsonic.retrofit.create(BrowsingService::class.java)

    fun getMusicFolders(): Call<ApiResponse> {
        Log.d(TAG, "getMusicFolders()")
        return browsingService.getMusicFolders(subsonic.params)
    }

    fun getGenres(): Call<ApiResponse> {
        Log.d(TAG, "getGenres()")
        return browsingService.getGenres(subsonic.params)
    }

    fun getArtists(): Call<ApiResponse> {
        Log.d(TAG, "getArtists()")
        return browsingService.getArtists(subsonic.params, Preferences.getActiveMusicFolderId())
    }

    fun getArtist(id: String?): Call<ApiResponse> {
        Log.d(TAG, "getArtist()")
        return browsingService.getArtist(subsonic.params, id)
    }

    fun getAlbum(id: String?): Call<ApiResponse> {
        Log.d(TAG, "getAlbum()")
        return browsingService.getAlbum(subsonic.params, id)
    }

    fun getSong(id: String?): Call<ApiResponse> {
        Log.d(TAG, "getSong()")
        return browsingService.getSong(subsonic.params, id)
    }

    fun getArtistInfo(id: String?): Call<ApiResponse> {
        Log.d(TAG, "getArtistInfo()")
        return browsingService.getArtistInfo(subsonic.params, id)
    }

    fun getArtistInfo2(id: String?): Call<ApiResponse> {
        Log.d(TAG, "getArtistInfo2()")
        return browsingService.getArtistInfo2(subsonic.params, id)
    }

    fun getAlbumInfo(id: String?): Call<ApiResponse> {
        Log.d(TAG, "getAlbumInfo()")
        return browsingService.getAlbumInfo(subsonic.params, id)
    }

    fun getAlbumInfo2(id: String?): Call<ApiResponse> {
        Log.d(TAG, "getAlbumInfo2()")
        return browsingService.getAlbumInfo2(subsonic.params, id)
    }

    fun getSimilarSongs(id: String?, count: Int): Call<ApiResponse> {
        Log.d(TAG, "getSimilarSongs()")
        return browsingService.getSimilarSongs(subsonic.params, id, count)
    }

    fun getSimilarSongs2(id: String?, limit: Int): Call<ApiResponse> {
        Log.d(TAG, "getSimilarSongs2()")
        return browsingService.getSimilarSongs2(subsonic.params, id, limit)
    }

    fun getTopSongs(artist: String?, count: Int): Call<ApiResponse> {
        Log.d(TAG, "getTopSongs()")
        return browsingService.getTopSongs(subsonic.params, artist, count)
    }

    private companion object {
        const val TAG = "BrowsingClient"
    }
}
