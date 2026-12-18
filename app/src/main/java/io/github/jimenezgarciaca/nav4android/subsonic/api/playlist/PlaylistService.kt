package io.github.jimenezgarciaca.nav4android.subsonic.api.playlist

import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.QueryMap

interface PlaylistService {
    @GET("getPlaylists")
    fun getPlaylists(@QueryMap params: Map<String, String>): Call<ApiResponse>

    @GET("getPlaylist")
    fun getPlaylist(@QueryMap params: Map<String, String>, @Query("id") id: String?): Call<ApiResponse>

    @GET("createPlaylist")
    fun createPlaylist(@QueryMap params: Map<String, String>, @Query("playlistId") playlistId: String?, @Query("name") name: String?, @Query("songId") songsId: ArrayList<String>?): Call<ApiResponse>

    /**
     * isPublic is nullable so a caller can decline to set a visibility at all. Retrofit leaves a
     * query parameter out of the request when its value is null, which is why public used to go
     * out on every call when it was a primitive.
     */
    @GET("updatePlaylist")
    fun updatePlaylist(@QueryMap params: Map<String, String>, @Query("playlistId") playlistId: String?, @Query("name") name: String?, @Query("public") isPublic: Boolean?, @Query("songIdToAdd") songIdToAdd: ArrayList<String>?, @Query("songIndexToRemove") songIndexToRemove: ArrayList<Int>?): Call<ApiResponse>

    @GET("deletePlaylist")
    fun deletePlaylist(@QueryMap params: Map<String, String>, @Query("id") id: String?): Call<ApiResponse>
}
