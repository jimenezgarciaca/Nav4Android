package io.github.jimenezgarciaca.nav4android.interfaces

import androidx.annotation.Keep

@Keep
interface SystemCallback {
    fun onError(exception: Exception) {}
    fun onSuccess(password: String?, token: String?, salt: String?) {}

    // The request failed at the transport. Defaults to onError, so a caller that does not care
    // which of the two happened behaves as it did before.
    fun onNetworkFailure(exception: Exception) {
        onError(exception)
    }
}
