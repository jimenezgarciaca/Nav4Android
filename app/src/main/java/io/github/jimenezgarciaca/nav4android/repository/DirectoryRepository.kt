package io.github.jimenezgarciaca.nav4android.repository

import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.MusicFolder
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

class DirectoryRepository {
    fun getMusicFolders(): MutableLiveData<List<MusicFolder>> {
        val liveMusicFolders = MutableLiveData<List<MusicFolder>>()

        App.getSubsonicClientInstance(false)
            .browsingClient
            .getMusicFolders()
            .enqueue(object : Callback<ApiResponse> {
                override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                    val folders = response.body()?.subsonicResponse?.musicFolders
                    if (response.isSuccessful && folders != null) {
                        liveMusicFolders.value = folders.musicFolders
                    }
                }

                override fun onFailure(call: Call<ApiResponse>, t: Throwable) {}
            })

        return liveMusicFolders
    }
}
