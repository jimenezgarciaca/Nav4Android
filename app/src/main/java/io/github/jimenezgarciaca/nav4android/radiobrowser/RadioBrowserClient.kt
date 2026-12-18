package io.github.jimenezgarciaca.nav4android.radiobrowser

import android.util.Log
import io.github.jimenezgarciaca.nav4android.BuildConfig
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Call
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

class RadioBrowserClient private constructor() {
    private val service: RadioBrowserService

    init {
        val mirrors = MIRRORS.shuffled()

        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
            }
            .addInterceptor(MirrorFailoverInterceptor(mirrors))
            .build()

        val retrofit = Retrofit.Builder()
            .baseUrl("https://" + mirrors[0] + "/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()

        service = retrofit.create(RadioBrowserService::class.java)
    }

    fun searchByName(name: String?): Call<List<RadioBrowserStation>> {
        Log.d(TAG, "searchByName: $name")
        return service.searchByName(name, SEARCH_LIMIT, "votes", true)
    }

    fun searchByCountryExact(country: String?): Call<List<RadioBrowserStation>> {
        Log.d(TAG, "searchByCountryExact: $country")
        return service.searchByCountryExact(country, SEARCH_LIMIT, "votes", true)
    }

    fun searchAdvanced(name: String?, country: String?, language: String?, tag: String?): Call<List<RadioBrowserStation>> {
        Log.d(TAG, "searchAdvanced: name=$name country=$country")
        val params = HashMap<String, String>()
        if (!name.isNullOrEmpty()) params["name"] = name
        if (!country.isNullOrEmpty()) params["country"] = country
        if (!language.isNullOrEmpty()) params["language"] = language
        if (!tag.isNullOrEmpty()) params["tag"] = tag
        params["limit"] = SEARCH_LIMIT.toString()
        params["order"] = "votes"
        params["reverse"] = "true"
        return service.searchStations(params)
    }

    fun getCountries(): Call<List<RadioBrowserCountry>> {
        Log.d(TAG, "getCountries")
        return service.getCountries()
    }

    // Retries the request against each mirror in turn until one responds or all fail.
    private class MirrorFailoverInterceptor(private val hosts: List<String>) : Interceptor {
        @Throws(IOException::class)
        override fun intercept(chain: Interceptor.Chain): Response {
            val original = chain.request()
            var lastError: IOException? = null
            for (host in hosts) {
                val request = original.newBuilder()
                    .url(original.url.newBuilder().host(host).build())
                    .build()
                try {
                    return chain.proceed(request)
                } catch (e: IOException) {
                    Log.w(TAG, "Mirror $host failed: ${e.message}")
                    lastError = e
                }
            }
            throw lastError ?: IOException("All radio-browser mirrors failed")
        }
    }

    companion object {
        private const val TAG = "RadioBrowserClient"
        private const val SEARCH_LIMIT = 30

        // radio-browser.info is served by a pool of mirrors; using a single host is a SPOF, so we
        // try the others in turn on network failure. Each mirror has a valid cert for its own host,
        // so rewriting the request host is TLS-safe.
        private val MIRRORS = listOf(
            "de1.api.radio-browser.info",
            "de2.api.radio-browser.info",
            "nl1.api.radio-browser.info",
            "at1.api.radio-browser.info",
        )
        private const val USER_AGENT = "Nav4Android/" + BuildConfig.VERSION_NAME

        private var instance: RadioBrowserClient? = null

        @JvmStatic
        @Synchronized
        fun getInstance(): RadioBrowserClient = instance ?: RadioBrowserClient().also { instance = it }
    }
}
