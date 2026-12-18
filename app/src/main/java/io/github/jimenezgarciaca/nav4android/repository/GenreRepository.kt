package io.github.jimenezgarciaca.nav4android.repository

import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.Genre
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

class GenreRepository {
    fun getGenres(random: Boolean, size: Int): MutableLiveData<List<Genre>> {
        val genres = MutableLiveData<List<Genre>>()

        App.getSubsonicClientInstance(false)
            .browsingClient
            .getGenres()
            .enqueue(object : Callback<ApiResponse> {
                override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                    val wrapper = response.body()?.subsonicResponse?.genres
                    if (!response.isSuccessful || wrapper == null) return
                    val genreList = wrapper.genres?.toMutableList()

                    if (genreList.isNullOrEmpty()) {
                        genres.value = emptyList()
                        return
                    }

                    if (random) genreList.shuffle()

                    genres.value = if (size != -1) {
                        genreList.subList(0, minOf(size, genreList.size))
                    } else {
                        genreList.sortedBy { it.genre }
                    }
                }

                override fun onFailure(call: Call<ApiResponse>, t: Throwable) {}
            })

        return genres
    }
}
