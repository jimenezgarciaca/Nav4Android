package io.github.jimenezgarciaca.nav4android.subsonic.api.internetradio

import android.util.Log
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import retrofit2.Call

class InternetRadioClient(private val subsonic: Subsonic) {
    private val service: InternetRadioService = subsonic.retrofit.create(InternetRadioService::class.java)

    fun getInternetRadioStations(): Call<ApiResponse> {
        Log.d(TAG, "getInternetRadioStations()")
        return service.getInternetRadioStations(subsonic.params)
    }

    fun createInternetRadioStation(streamUrl: String?, name: String?, homepageUrl: String?): Call<ApiResponse> {
        Log.d(TAG, "createInternetRadioStation()")
        return service.createInternetRadioStation(subsonic.params, streamUrl, name, homepageUrl)
    }

    fun updateInternetRadioStation(id: String?, streamUrl: String?, name: String?, homepageUrl: String?): Call<ApiResponse> {
        Log.d(TAG, "updateInternetRadioStation()")
        return service.updateInternetRadioStation(subsonic.params, id, streamUrl, name, homepageUrl)
    }

    fun deleteInternetRadioStation(id: String?): Call<ApiResponse> {
        Log.d(TAG, "deleteInternetRadioStation()")
        return service.deleteInternetRadioStation(subsonic.params, id)
    }

    private companion object {
        const val TAG = "InternetRadioClient"
    }
}
