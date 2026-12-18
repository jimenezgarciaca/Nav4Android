package io.github.jimenezgarciaca.nav4android.subsonic.api.system

import android.util.Log
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import retrofit2.Call
import io.github.jimenezgarciaca.nav4android.util.Preferences
import java.util.concurrent.TimeUnit

class SystemClient(private val subsonic: Subsonic) {
    private val service: SystemService = subsonic.retrofit.create(SystemService::class.java)

    fun ping(): Call<ApiResponse> {
        Log.d(TAG, "ping()")
        val pingCall = service.ping(subsonic.params)
        // Límite corto: si el servidor no contesta, la app no se queda esperando para avisar.
        val timeoutSeconds = minOf(Preferences.getNetworkPingTimeout() * 2, 10)
        pingCall.timeout().timeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        return pingCall
    }

    fun getOpenSubsonicExtensions(): Call<ApiResponse> {
        Log.d(TAG, "getOpenSubsonicExtensions()")
        return service.getOpenSubsonicExtensions(subsonic.params)
    }

    private companion object {
        const val TAG = "SystemClient"
    }
}
