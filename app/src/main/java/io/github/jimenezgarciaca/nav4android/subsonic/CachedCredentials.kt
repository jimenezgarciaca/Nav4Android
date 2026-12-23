package io.github.jimenezgarciaca.nav4android.subsonic

import okhttp3.HttpUrl
import okhttp3.Interceptor

/**
 * La caché HTTP de la API usa la URL como clave y la guarda en disco. Las peticiones de Subsonic
 * llevan usuario, token y sal en la URL, así que la caché guardaba credenciales válidas (revisión de
 * seguridad R5-2). Antes de la caché se quitan de la URL y se apartan en una etiqueta de la
 * petición; después de la caché, ya camino del servidor, se vuelven a poner. La respuesta vuelve
 * con la petición sin credenciales, que es lo que la caché guarda.
 */
object CachedCredentials {
    private val NAMES = setOf("u", "p", "t", "s")

    /** Lo apartado de una petición: los parámetros de credenciales, en su orden. */
    class Stash(val params: List<Pair<String, String?>>)

    /** La URL sin credenciales y lo que se ha quitado; null si no llevaba ninguna. */
    fun strip(url: HttpUrl): Pair<HttpUrl, Stash>? {
        val taken = (0 until url.querySize)
            .filter { url.queryParameterName(it) in NAMES }
            .map { url.queryParameterName(it) to url.queryParameterValue(it) }
        if (taken.isEmpty()) return null
        val builder = url.newBuilder()
        NAMES.forEach { builder.removeAllQueryParameters(it) }
        return builder.build() to Stash(taken)
    }

    fun restore(url: HttpUrl, stash: Stash): HttpUrl {
        val builder = url.newBuilder()
        stash.params.forEach { (name, value) -> builder.addQueryParameter(name, value) }
        return builder.build()
    }

    /** Interceptor de aplicación (antes de la caché). */
    val stripInterceptor = Interceptor { chain ->
        val request = chain.request()
        val stripped = strip(request.url) ?: return@Interceptor chain.proceed(request)
        chain.proceed(request.newBuilder().url(stripped.first).tag(Stash::class.java, stripped.second).build())
    }

    /** Interceptor de red (después de la caché): el primero, para que la respuesta lleve la petición sin credenciales. */
    val restoreInterceptor = Interceptor { chain ->
        val request = chain.request()
        val stash = request.tag(Stash::class.java) ?: return@Interceptor chain.proceed(request)
        val response = chain.proceed(request.newBuilder().url(restore(request.url, stash)).build())
        response.newBuilder().request(request).build()
    }
}
