package io.github.jimenezgarciaca.nav4android.subsonic.api.albumsonglist

import android.util.Log
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import retrofit2.Call
import io.github.jimenezgarciaca.nav4android.util.Preferences

class AlbumSongListClient(private val subsonic: Subsonic) {
    private val service: AlbumSongListService = subsonic.retrofit.create(AlbumSongListService::class.java)

    fun getAlbumList(type: String?, size: Int, offset: Int): Call<ApiResponse> {
        Log.d(TAG, "getAlbumList()")
        return service.getAlbumList(subsonic.params, type, size, offset)
    }

    fun getAlbumList2(type: String?, size: Int, offset: Int, fromYear: Int?, toYear: Int?): Call<ApiResponse> {
        Log.d(TAG, "getAlbumList2()")
        return service.getAlbumList2(subsonic.params, type, size, offset, fromYear, toYear, Preferences.getActiveMusicFolderId())
    }

    fun getAlbumList2ByGenre(genre: String?, size: Int, offset: Int): Call<ApiResponse> {
        Log.d(TAG, "getAlbumList2ByGenre()")
        return service.getAlbumList2ByGenre(subsonic.params, "byGenre", genre, size, offset, Preferences.getActiveMusicFolderId())
    }

    fun getRandomSongs(size: Int, fromYear: Int?, toYear: Int?): Call<ApiResponse> {
        Log.d(TAG, "getRandomSongs()")
        return service.getRandomSongs(subsonic.params, size, fromYear, toYear, Preferences.getActiveMusicFolderId())
    }

    fun getRandomSongs(size: Int, fromYear: Int?, toYear: Int?, genre: String?): Call<ApiResponse> {
        Log.d(TAG, "getRandomSongs()")
        return service.getRandomSongs(subsonic.params, size, fromYear, toYear, genre, Preferences.getActiveMusicFolderId())
    }

    fun getSongsByGenre(genre: String?, count: Int, offset: Int): Call<ApiResponse> {
        Log.d(TAG, "getSongsByGenre()")
        return service.getSongsByGenre(subsonic.params, genre, count, offset, Preferences.getActiveMusicFolderId())
    }

    fun getStarred(): Call<ApiResponse> {
        Log.d(TAG, "getStarred()")
        return service.getStarred(subsonic.params)
    }

    fun getStarred2(): Call<ApiResponse> {
        Log.d(TAG, "getStarred2()")
        return service.getStarred2(subsonic.params)
    }

    private companion object {
        const val TAG = "AlbumSongListClient"
    }
}
