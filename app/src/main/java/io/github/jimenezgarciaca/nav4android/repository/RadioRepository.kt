package io.github.jimenezgarciaca.nav4android.repository

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.InternetRadioStationCache
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.InternetRadioStation
import io.github.jimenezgarciaca.nav4android.util.RadioCoverArtDownloader
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

class RadioRepository {
    fun getInternetRadioStations(): MutableLiveData<List<InternetRadioStation>> {
        val radioStation = MutableLiveData<List<InternetRadioStation>>(ArrayList())

        App.getSubsonicClientInstance(false)
            .internetRadioClient
            .getInternetRadioStations()
            .enqueue(object : Callback<ApiResponse> {
                override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                    val stations = response.body()?.subsonicResponse?.internetRadioStations?.internetRadioStations
                    if (response.isSuccessful && stations != null) {
                        cacheSubsonicStations(stations)
                        val sorted = ArrayList(stations)
                        sortByName(sorted)
                        radioStation.postValue(sorted)
                    } else {
                        fallbackToCache(radioStation)
                    }
                }

                override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
                    fallbackToCache(radioStation)
                }
            })

        return radioStation
    }

    private fun cacheSubsonicStations(stations: List<InternetRadioStation>) {
        Thread {
            val dao = AppDatabase.getInstance().internetRadioStationDao()
            dao.deleteSubsonic()
            val cacheList = stations.map { InternetRadioStationCache(it) }
            dao.insertAll(cacheList)

            for (cache in cacheList) {
                val coverArtUrl = cache.coverArtUrl
                if (!coverArtUrl.isNullOrEmpty()) RadioCoverArtDownloader.downloadCoverArt(cache.id, coverArtUrl)
            }
        }.start()
    }

    private fun fallbackToCache(liveData: MutableLiveData<List<InternetRadioStation>>) {
        Thread {
            val cached = AppDatabase.getInstance().internetRadioStationDao().getAll()
                .map { it.toInternetRadioStation() }
                .toMutableList()
            if (cached.isNotEmpty()) {
                sortByName(cached)
                liveData.postValue(cached)
            }
        }.start()
    }

    private fun sortByName(stations: MutableList<InternetRadioStation>) {
        stations.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name ?: "" })
    }

    fun createInternetRadioStation(name: String?, streamURL: String?, homepageURL: String?): Call<ApiResponse> =
        App.getSubsonicClientInstance(false).internetRadioClient.createInternetRadioStation(streamURL, name, homepageURL)

    fun updateInternetRadioStation(id: String?, name: String?, streamURL: String?, homepageURL: String?): Call<ApiResponse> =
        App.getSubsonicClientInstance(false).internetRadioClient.updateInternetRadioStation(id, streamURL, name, homepageURL)

    fun deleteInternetRadioStation(id: String?): Call<ApiResponse> =
        App.getSubsonicClientInstance(false).internetRadioClient.deleteInternetRadioStation(id)

    companion object {
        // Al cerrar sesión o cambiar de servidor: las emisoras (y sus carátulas) son de esa cuenta.
        @JvmStatic
        fun clearServerStations() {
            Thread {
                val dao = AppDatabase.getInstance().internetRadioStationDao()
                for (cache in dao.getAll()) RadioCoverArtDownloader.deleteCoverArt(cache.id)
                dao.deleteSubsonic()
            }.start()
        }
    }
}
