package io.github.jimenezgarciaca.nav4android.glide

import android.net.Uri
import androidx.annotation.VisibleForTesting
import com.bumptech.glide.Priority
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.Options
import com.bumptech.glide.load.data.DataFetcher
import com.bumptech.glide.load.model.ModelLoader
import com.bumptech.glide.load.model.ModelLoaderFactory
import com.bumptech.glide.load.model.MultiModelLoaderFactory
import com.bumptech.glide.signature.ObjectKey
import io.github.jimenezgarciaca.nav4android.subsonic.utils.StringUtil
import io.github.jimenezgarciaca.nav4android.util.ClientCertManager
import io.github.jimenezgarciaca.nav4android.util.ServerHeaders
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

class IPv6StringLoader private constructor(private val client: OkHttpClient) : ModelLoader<String, InputStream> {

    override fun handles(model: String): Boolean = model.startsWith("http://") || model.startsWith("https://")

    override fun buildLoadData(model: String, width: Int, height: Int, options: Options): ModelLoader.LoadData<InputStream>? {
        if (!handles(model)) return null
        return ModelLoader.LoadData(ObjectKey(cacheKey(model)), IPv6StreamFetcher(client, model))
    }

    private class IPv6StreamFetcher(private val client: OkHttpClient, private val model: String) : DataFetcher<InputStream> {
        private var call: Call? = null
        private var response: Response? = null

        override fun loadData(priority: Priority, callback: DataFetcher.DataCallback<in InputStream>) {
            try {
                val newCall = client.newCall(Request.Builder().url(model).build())
                call = newCall
                val result = newCall.execute()
                response = result
                if (!result.isSuccessful) {
                    callback.onLoadFailed(IOException("Request failed with status code: ${result.code}"))
                    return
                }
                callback.onDataReady(result.body.byteStream())
            } catch (e: IOException) {
                callback.onLoadFailed(e)
            } catch (e: IllegalArgumentException) {
                callback.onLoadFailed(e)
            }
        }

        override fun cleanup() {
            response?.close()
        }

        override fun cancel() {
            call?.cancel()
        }

        override fun getDataClass(): Class<InputStream> = InputStream::class.java

        override fun getDataSource(): DataSource = DataSource.REMOTE
    }

    class Factory : ModelLoaderFactory<String, InputStream> {
        private val client = buildClient()

        override fun build(multiFactory: MultiModelLoaderFactory): ModelLoader<String, InputStream> = IPv6StringLoader(client)

        override fun teardown() {
            // No-op
        }
    }

    /** Loads http(s) [Uri] models with the same client as [String] models. */
    class UriFactory : ModelLoaderFactory<Uri, InputStream> {
        private val client = buildClient()

        override fun build(multiFactory: MultiModelLoaderFactory): ModelLoader<Uri, InputStream> {
            val stringLoader = IPv6StringLoader(client)
            return object : ModelLoader<Uri, InputStream> {
                override fun buildLoadData(model: Uri, width: Int, height: Int, options: Options): ModelLoader.LoadData<InputStream>? =
                    stringLoader.buildLoadData(model.toString(), width, height, options)

                override fun handles(model: Uri): Boolean = stringLoader.handles(model.toString())
            }
        }

        override fun teardown() {
            // No-op
        }
    }

    companion object {
        private const val DEFAULT_TIMEOUT_MS = 2500L

        // Límite de la petición entera: los de conexión y lectura no acotan una descarga lenta, y el
        // proveedor de carátulas de Android Auto espera a que termine.
        private const val CALL_TIMEOUT_S = 20L

        /**
         * Las direcciones de la API de Subsonic llevan u, p, t y s, y el token y la sal cambian en
         * cada inicio de sesión: con la dirección completa como clave, la caché de carátulas dejaba
         * de servir al volver a entrar. Las demás direcciones (carátulas externas de radio) se usan
         * tal cual.
         */
        @VisibleForTesting
        @JvmStatic
        fun cacheKey(model: String): String =
            if (model.contains("/rest/")) StringUtil.withoutCredentials(model) ?: model else model

        private fun buildClient(): OkHttpClient {
            val builder = OkHttpClient.Builder()
                .connectTimeout(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(CALL_TIMEOUT_S, TimeUnit.SECONDS)
                .addNetworkInterceptor(ServerHeaders.createInterceptor())
            ClientCertManager.sslSocketFactory?.let { builder.sslSocketFactory(it, ClientCertManager.trustManager) }
            return builder.build()
        }
    }
}
