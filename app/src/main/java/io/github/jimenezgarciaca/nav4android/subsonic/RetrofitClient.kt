package io.github.jimenezgarciaca.nav4android.subsonic

import android.util.Log
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.BuildConfig
import io.github.jimenezgarciaca.nav4android.subsonic.models.Bookmarks
import io.github.jimenezgarciaca.nav4android.subsonic.models.BookmarksDeserializer
import io.github.jimenezgarciaca.nav4android.subsonic.utils.CacheUtil
import io.github.jimenezgarciaca.nav4android.subsonic.utils.EmptyDateTypeAdapter
import io.github.jimenezgarciaca.nav4android.subsonic.utils.StringUtil
import io.github.jimenezgarciaca.nav4android.util.ClientCertManager
import io.github.jimenezgarciaca.nav4android.util.ServerHeaders
import com.google.gson.GsonBuilder
import okhttp3.Cache
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.io.IOException
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * Crea el Retrofit de cada cliente de Subsonic. Todos comparten un único OkHttpClient: antes cada
 * cliente de API creaba el suyo, con su propio pool de conexiones y su propia Cache sobre la raíz
 * del directorio de caché, que también guarda la de Glide (varias DiskLruCache sobre el mismo
 * diario se pisan, y si OkHttp da uno por corrupto vacía todo el directorio).
 */
object RetrofitClient {
    private const val TAG = "RetrofitClient"

    /** Syntactically valid but unreachable; used only when no usable server URL is configured. */
    private const val PLACEHOLDER_BASE_URL = "https://localhost/rest/"

    private const val CACHE_SIZE = 10L * 1024 * 1024

    private val gson = GsonBuilder()
        .registerTypeAdapter(Date::class.java, EmptyDateTypeAdapter())
        .registerTypeAdapter(Bookmarks::class.java, BookmarksDeserializer())
        .setLenient()
        .create()

    // Carpeta nueva desde R5: la anterior ("http") guardaba URLs con credenciales y se borra.
    private val cache: Cache by lazy {
        val dir = App.getContext().cacheDir
        Thread { File(dir, "http").deleteRecursively() }.start()
        Cache(File(dir, "api"), CACHE_SIZE)
    }

    private val httpClient: OkHttpClient by lazy { buildHttpClient() }

    @JvmStatic
    fun create(baseUrl: String?): Retrofit = Retrofit.Builder()
        .baseUrl(sanitizeBaseUrl(baseUrl))
        .addConverterFactory(GsonConverterFactory.create(gson))
        .client(httpClient)
        .build()

    /** Al cerrar sesión: las respuestas guardadas son de esa cuenta. */
    @JvmStatic
    fun evictCache() {
        Thread {
            try {
                cache.evictAll()
            } catch (e: IOException) {
                Log.w(TAG, "No se pudo vaciar la caché HTTP", e)
            }
        }.start()
    }

    /**
     * Retrofit requires a syntactically valid base URL with an http/https scheme AND a parseable
     * host, throwing IllegalArgumentException otherwise. Two distinct failure modes reach here:
     *
     *  - unconfigured / blank / scheme-less address (timed-out first login, signed out)
     *    -> "Expected URL scheme 'http' or 'https'" (issues #776, #758)
     *  - a scheme is present but the host is malformed, e.g. a typo'd FQDN with a space
     *    ("http://navi.example com") -> "Invalid URL host" (issue #795)
     *
     * Parsing with OkHttp (the same parser Retrofit uses) catches both: an unparseable address
     * yields null, so we fall back to an unreachable placeholder. The client then builds and
     * requests fail through the normal onFailure callbacks instead of taking down the process.
     */
    private fun sanitizeBaseUrl(url: String?): String {
        val trimmed = url?.trim().orEmpty()
        val parsed = trimmed.toHttpUrlOrNull()
        return if (parsed != null && parsed.host.isNotEmpty()) {
            trimmed
        } else {
            PLACEHOLDER_BASE_URL
        }
    }

    private fun buildHttpClient(): OkHttpClient {
        val cacheUtil = CacheUtil(60 * 60 * 24 * 30)

        val builder = OkHttpClient.Builder()
            .callTimeout(2, TimeUnit.MINUTES)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(getHttpLoggingInterceptor())
            .addInterceptor(cacheUtil.offlineInterceptor)
            .addInterceptor(CachedCredentials.stripInterceptor)
            .addNetworkInterceptor(CachedCredentials.restoreInterceptor)
            .addNetworkInterceptor(ServerHeaders.createInterceptor())
            .cache(cache)
        ClientCertManager.sslSocketFactory?.let { sslSocketFactory ->
            builder.sslSocketFactory(sslSocketFactory, ClientCertManager.trustManager)
        }
        return builder.build()
    }

    // Las direcciones llevan u, p, t y s en la consulta: se tachan antes de llegar al registro.
    private fun getHttpLoggingInterceptor(): HttpLoggingInterceptor {
        val loggingInterceptor = HttpLoggingInterceptor(object : HttpLoggingInterceptor.Logger {
            override fun log(message: String) {
                Log.d(TAG, StringUtil.redactCredentials(message) ?: "")
            }
        })
        if (BuildConfig.DEBUG) {
            loggingInterceptor.setLevel(HttpLoggingInterceptor.Level.HEADERS)
        } else {
            loggingInterceptor.setLevel(HttpLoggingInterceptor.Level.NONE)
        }
        return loggingInterceptor
    }
}
