package io.github.jimenezgarciaca.nav4android.subsonic.api.mediaannotation

import android.util.Log
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import retrofit2.Call

class MediaAnnotationClient(private val subsonic: Subsonic) {
    private val service: MediaAnnotationService = subsonic.retrofit.create(MediaAnnotationService::class.java)

    fun star(id: String?, albumId: String?, artistId: String?): Call<ApiResponse> {
        Log.d(TAG, "star()")
        return service.star(subsonic.params, id, albumId, artistId)
    }

    fun unstar(id: String?, albumId: String?, artistId: String?): Call<ApiResponse> {
        Log.d(TAG, "unstar()")
        return service.unstar(subsonic.params, id, albumId, artistId)
    }

    fun setRating(id: String?, rating: Int): Call<ApiResponse> {
        Log.d(TAG, "setRating()")
        return service.setRating(subsonic.params, id, rating)
    }

    fun scrobble(id: String?, submission: Boolean): Call<ApiResponse> {
        Log.d(TAG, "scrobble()")
        return service.scrobble(subsonic.params, id, submission)
    }

    private companion object {
        const val TAG = "MediaAnnotationClient"
    }
}
