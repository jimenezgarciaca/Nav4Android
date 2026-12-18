package io.github.jimenezgarciaca.nav4android.interfaces

import androidx.annotation.Keep

@Keep
interface StarCallback {
    fun onError() {}
    fun onSuccess() {}

    fun onRefused() {}
}
