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
import java.util.UUID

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
                        mergeWithLocal(radioStation, stations)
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

    private fun mergeWithLocal(liveData: MutableLiveData<List<InternetRadioStation>>, subsonicStations: List<InternetRadioStation>) {
        Thread {
            val localStations = AppDatabase.getInstance().internetRadioStationDao().getLocal()
                .map { it.toInternetRadioStation() }
            val merged = ArrayList(subsonicStations)
            merged.addAll(localStations)
            sortByName(merged)
            liveData.postValue(merged)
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

    fun createLocalStation(
        name: String?,
        streamUrl: String?,
        homepageUrl: String?,
        coverArtUrl: String?,
        onComplete: Runnable?,
    ) {
        Thread {
            val id = "local_" + UUID.randomUUID().toString()
            val cache = InternetRadioStationCache()
            cache.id = id
            cache.name = name
            cache.streamUrl = streamUrl
            cache.homePageUrl = homepageUrl
            cache.source = InternetRadioStationCache.SOURCE_LOCAL
            cache.coverArtUrl = coverArtUrl

            AppDatabase.getInstance().internetRadioStationDao().insert(cache)

            if (!coverArtUrl.isNullOrEmpty()) RadioCoverArtDownloader.downloadCoverArt(id, coverArtUrl)

            postToMain(onComplete)
        }.start()
    }

    fun updateLocalStation(
        id: String?,
        name: String?,
        streamUrl: String?,
        homepageUrl: String?,
        coverArtUrl: String?,
        onComplete: Runnable?,
    ) {
        Thread {
            val dao = AppDatabase.getInstance().internetRadioStationDao()
            val cache = dao.getById(id)
            if (cache != null) {
                cache.name = name
                cache.streamUrl = streamUrl
                cache.homePageUrl = homepageUrl
                cache.coverArtUrl = coverArtUrl
                dao.update(cache)

                if (!coverArtUrl.isNullOrEmpty()) RadioCoverArtDownloader.downloadCoverArt(id, coverArtUrl)
            }
            postToMain(onComplete)
        }.start()
    }

    fun deleteLocalStation(id: String?, onComplete: Runnable?) {
        Thread {
            AppDatabase.getInstance().internetRadioStationDao().deleteById(id)
            RadioCoverArtDownloader.deleteCoverArt(id)
            postToMain(onComplete)
        }.start()
    }

    private fun postToMain(onComplete: Runnable?) {
        if (onComplete != null) Handler(Looper.getMainLooper()).post(onComplete)
    }

    fun isLocalStation(stationId: String?): Boolean = stationId != null && stationId.startsWith("local_")

    fun createInternetRadioStation(name: String?, streamURL: String?, homepageURL: String?): Call<ApiResponse> =
        App.getSubsonicClientInstance(false).internetRadioClient.createInternetRadioStation(streamURL, name, homepageURL)

    fun updateInternetRadioStation(id: String?, name: String?, streamURL: String?, homepageURL: String?): Call<ApiResponse> =
        App.getSubsonicClientInstance(false).internetRadioClient.updateInternetRadioStation(id, streamURL, name, homepageURL)

    fun deleteInternetRadioStation(id: String?): Call<ApiResponse> =
        App.getSubsonicClientInstance(false).internetRadioClient.deleteInternetRadioStation(id)

    companion object {
        // Al cerrar sesión o cambiar de servidor: las emisoras del servidor (y sus carátulas) son de
        // esa cuenta. Las creadas en el móvil se conservan.
        @JvmStatic
        fun clearServerStations() {
            Thread {
                val dao = AppDatabase.getInstance().internetRadioStationDao()
                for (cache in dao.getAll()) {
                    if (InternetRadioStationCache.SOURCE_LOCAL != cache.source) RadioCoverArtDownloader.deleteCoverArt(cache.id)
                }
                dao.deleteSubsonic()
            }.start()
        }
    }
}
