package io.github.jimenezgarciaca.nav4android.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.github.jimenezgarciaca.nav4android.App

object NetworkUtil {
    @JvmStatic
    fun isOffline(): Boolean {
        val connectivityManager =
            App.getContext().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = connectivityManager.activeNetwork ?: return true
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return true
        return !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
            !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
