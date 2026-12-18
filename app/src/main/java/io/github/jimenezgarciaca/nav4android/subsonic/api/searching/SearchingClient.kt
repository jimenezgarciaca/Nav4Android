package io.github.jimenezgarciaca.nav4android.subsonic.api.searching

import android.util.Log
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import retrofit2.Call
import io.github.jimenezgarciaca.nav4android.util.Preferences

class SearchingClient(private val subsonic: Subsonic) {
    private val service: SearchingService = subsonic.retrofit.create(SearchingService::class.java)

    fun search3(query: String?, songCount: Int, songOffset: Int, albumCount: Int, albumOffset: Int, artistCount: Int, artistOffset: Int): Call<ApiResponse> {
        Log.d(TAG, "search3()")
        return service.search3(subsonic.params, query, songCount, songOffset, albumCount, albumOffset, artistCount, artistOffset, Preferences.getActiveMusicFolderId())
    }

    private companion object {
        const val TAG = "SearchingClient"
    }
}
