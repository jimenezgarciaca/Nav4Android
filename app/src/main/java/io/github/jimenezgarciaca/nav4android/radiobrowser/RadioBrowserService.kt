package io.github.jimenezgarciaca.nav4android.radiobrowser

import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.QueryMap

interface RadioBrowserService {
    @GET("json/stations/search")
    fun searchStations(@QueryMap params: Map<String, String>): Call<List<RadioBrowserStation>>

    @GET("json/stations/search")
    fun searchByName(
        @Query("name") name: String?,
        @Query("limit") limit: Int,
        @Query("order") order: String,
        @Query("reverse") reverse: Boolean,
    ): Call<List<RadioBrowserStation>>

    @GET("json/stations/search")
    fun searchByCountryExact(
        @Query("countryexact") country: String?,
        @Query("limit") limit: Int,
        @Query("order") order: String,
        @Query("reverse") reverse: Boolean,
    ): Call<List<RadioBrowserStation>>

    @GET("json/countries")
    fun getCountries(): Call<List<RadioBrowserCountry>>
}
