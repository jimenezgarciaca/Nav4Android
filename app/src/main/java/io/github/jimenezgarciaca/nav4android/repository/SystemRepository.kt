package io.github.jimenezgarciaca.nav4android.repository

import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.interfaces.SystemCallback
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.OpenSubsonicExtension
import io.github.jimenezgarciaca.nav4android.subsonic.models.ResponseStatus
import io.github.jimenezgarciaca.nav4android.subsonic.models.SubsonicResponse
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.IOException

class SystemRepository {
    fun checkUserCredential(callback: SystemCallback) {
        checkUserCredential(App.getSubsonicClientInstance(false), callback)
    }

    // Takes the client so a server can be reached before anything about it is saved.
    fun checkUserCredential(client: Subsonic, callback: SystemCallback) {
        client.systemClient.ping().enqueue(object : Callback<ApiResponse> {
            override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                val body = response.body()?.subsonicResponse
                if (body == null) {
                    callback.onError(Exception(response.code().toString()))
                    return
                }
                // Comparado desde la constante: una respuesta sin status reventaba aquí.
                when (body.status) {
                    ResponseStatus.FAILED -> {
                        val apiError = body.error
                        callback.onError(
                            Exception(if (apiError != null) "${apiError.code} - ${apiError.message}" else "Unknown server error")
                        )
                    }
                    ResponseStatus.OK -> {
                        val url = response.raw().request.url
                        callback.onSuccess(url.queryParameter("p"), url.queryParameter("t"), url.queryParameter("s"))
                    }
                    else -> callback.onError(Exception("Empty response"))
                }
            }

            override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
                // Retrofit sends a body it cannot read here too, so a server answering
                // something that is not Subsonic would otherwise read as a network fault.
                val failure = Exception(t.message)
                if (t is IOException) callback.onNetworkFailure(failure) else callback.onError(failure)
            }
        })
    }

    fun ping(): MutableLiveData<SubsonicResponse?> = ping(App.getSubsonicClientInstance(false))

    private fun ping(client: Subsonic): MutableLiveData<SubsonicResponse?> {
        val pingResult = MutableLiveData<SubsonicResponse?>()

        client.systemClient.ping().enqueue(object : Callback<ApiResponse> {
            override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                // Un 200 con status "failed" (credenciales malas, por ejemplo) no es un
                // servidor utilizable.
                val body = if (response.isSuccessful) response.body()?.subsonicResponse else null
                pingResult.postValue(if (body != null && ResponseStatus.OK == body.status) body else null)
            }

            override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
                pingResult.postValue(null)
            }
        })

        return pingResult
    }

    fun getOpenSubsonicExtensions(): MutableLiveData<List<OpenSubsonicExtension>?> {
        val extensionsResult = MutableLiveData<List<OpenSubsonicExtension>?>()

        App.getSubsonicClientInstance(false)
            .systemClient
            .getOpenSubsonicExtensions()
            .enqueue(object : Callback<ApiResponse> {
                override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                    val body = response.body()
                    if (response.isSuccessful && body != null) {
                        extensionsResult.postValue(body.subsonicResponse.openSubsonicExtensions)
                    }
                }

                override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
                    extensionsResult.postValue(null)
                }
            })

        return extensionsResult
    }
}
