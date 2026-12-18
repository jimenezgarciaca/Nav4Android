package io.github.jimenezgarciaca.nav4android.subsonic.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import io.github.jimenezgarciaca.nav4android.App
import okhttp3.Interceptor

class CacheUtil(private val maxStale: Int) { // maxStale en segundos

    // Sin red se responde con lo guardado aunque esté caducado, para seguir viendo la biblioteca.
    @JvmField
    val offlineInterceptor = Interceptor { chain ->
        var request = chain.request()
        if (!isConnected()) {
            request = request.newBuilder()
                .header("Cache-Control", "public, only-if-cached, max-stale=$maxStale")
                .removeHeader("Pragma")
                .build()
        }
        chain.proceed(request)
    }

    companion object {
        // Public so a caller can tell an unreachable server from a phone with no network at all.
        // The offline branch above answers a synthetic 504 in that case, which says nothing on its own.
        @JvmStatic
        fun isConnected(): Boolean {
            val connectivityManager =
                App.getContext().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return false
            val network = connectivityManager.activeNetwork ?: return false
            val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false

            val hasAppropriateTransport = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                !hasAppropriateTransport
            ) {
                return hasNetworkUnderVpn(connectivityManager)
            }

            if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
            return hasAppropriateTransport
        }

        // Before Android 10 a VPN can report only TRANSPORT_VPN even while it runs over another
        // network. getActiveNetworkInfo() describes the network under the VPN there, and is null
        // when it has none.
        @Suppress("DEPRECATION")
        private fun hasNetworkUnderVpn(connectivityManager: ConnectivityManager): Boolean {
            val info = connectivityManager.activeNetworkInfo
            return info != null && info.isConnected
        }
    }
}
