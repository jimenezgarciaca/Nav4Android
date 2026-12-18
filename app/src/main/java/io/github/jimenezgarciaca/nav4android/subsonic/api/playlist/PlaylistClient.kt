package io.github.jimenezgarciaca.nav4android.subsonic.api.playlist

import android.util.Log
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import retrofit2.Call

class PlaylistClient(private val subsonic: Subsonic) {
    private val service: PlaylistService = subsonic.retrofit.create(PlaylistService::class.java)

    fun getPlaylists(): Call<ApiResponse> {
        Log.d(TAG, "getPlaylists()")
        return service.getPlaylists(subsonic.params)
    }

    fun getPlaylist(id: String?): Call<ApiResponse> {
        Log.d(TAG, "getPlaylist()")
        return service.getPlaylist(subsonic.params, id)
    }

    fun createPlaylist(playlistId: String?, name: String?, songsId: ArrayList<String>?): Call<ApiResponse> {
        Log.d(TAG, "createPlaylist()")
        return service.createPlaylist(subsonic.params, playlistId, name, songsId)
    }

    fun updatePlaylist(
        playlistId: String?,
        name: String?,
        isPublic: Boolean?,
        songIdToAdd: ArrayList<String>?,
        songIndexToRemove: ArrayList<Int>?,
    ): Call<ApiResponse> {
        Log.d(TAG, "updatePlaylist()")
        return service.updatePlaylist(subsonic.params, playlistId, name, isPublic, songIdToAdd, songIndexToRemove)
    }

    fun deletePlaylist(id: String?): Call<ApiResponse> {
        Log.d(TAG, "deletePlaylist()")
        return service.deletePlaylist(subsonic.params, id)
    }

    private companion object {
        const val TAG = "PlaylistClient"
    }
}
