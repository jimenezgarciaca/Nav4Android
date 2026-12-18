package io.github.jimenezgarciaca.nav4android.subsonic.api.bookmarks

import android.util.Log
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import retrofit2.Call

class BookmarksClient(private val subsonic: Subsonic) {
    private val service: BookmarksService = subsonic.retrofit.create(BookmarksService::class.java)

    fun getPlayQueue(): Call<ApiResponse> {
        Log.d(TAG, "getPlayQueue()")
        return service.getPlayQueue(subsonic.params)
    }

    fun savePlayQueue(ids: List<String>?, current: String?, position: Long): Call<ApiResponse> {
        Log.d(TAG, "savePlayQueue()")
        return service.savePlayQueue(subsonic.params, ids, current, position)
    }

    fun getBookmarks(): Call<ApiResponse> {
        Log.d(TAG, "getBookmarks()")
        return service.getBookmarks(subsonic.params)
    }

    fun createBookmark(id: String?, positionMs: Long): Call<ApiResponse> {
        Log.d(TAG, "createBookmark() id=$id position=$positionMs")
        return service.createBookmark(subsonic.params, id, positionMs)
    }

    fun deleteBookmark(id: String?): Call<ApiResponse> {
        Log.d(TAG, "deleteBookmark() id=$id")
        return service.deleteBookmark(subsonic.params, id)
    }

    private companion object {
        const val TAG = "BookmarksClient"
    }
}
