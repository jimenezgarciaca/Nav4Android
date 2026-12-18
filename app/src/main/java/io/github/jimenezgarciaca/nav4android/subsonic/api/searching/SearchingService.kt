package io.github.jimenezgarciaca.nav4android.subsonic.api.searching

import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.QueryMap

interface SearchingService {
    @GET("search3")
    fun search3(@QueryMap params: Map<String, String>, @Query("query") query: String?, @Query("songCount") songCount: Int, @Query("songOffset") songOffset: Int, @Query("albumCount") albumCount: Int, @Query("albumOffset") albumOffset: Int, @Query("artistCount") artistCount: Int, @Query("artistOffset") artistOffset: Int, @Query("musicFolderId") musicFolderId: String?): Call<ApiResponse>
}
