package io.github.jimenezgarciaca.nav4android.repository

import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.SubsonicResponse
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

/**
 * Encola la llamada y entrega la respuesta Subsonic, o null si el servidor respondió con error o
 * sin cuerpo. [onFailure] cubre solo el fallo de red.
 */
internal fun Call<ApiResponse>.enqueueSubsonic(
    onFailure: (Throwable) -> Unit = {},
    onResponse: (SubsonicResponse?) -> Unit,
) {
    enqueue(object : Callback<ApiResponse> {
        override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
            onResponse(if (response.isSuccessful) response.body()?.subsonicResponse else null)
        }

        override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
            onFailure(t)
        }
    })
}

/** Barajada y recortada a [size], o tal cual si no hace falta azar. */
internal fun <T> pick(items: List<T>, random: Boolean, size: Int): List<T> {
    if (!random) return items
    val shuffled = items.shuffled()
    return shuffled.subList(0, minOf(size, shuffled.size))
}

/**
 * Lee en otro hilo y espera el resultado. Los llamantes antiguos consultan Room así desde el hilo
 * principal; si el hilo se interrumpe se devuelve [default].
 */
internal fun <T> readBlocking(default: T, read: () -> T): T {
    var result = default
    val thread = Thread { result = read() }
    thread.start()
    try {
        thread.join()
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        return default
    }
    return result
}
