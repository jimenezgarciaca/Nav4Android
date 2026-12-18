package io.github.jimenezgarciaca.nav4android.interfaces

import androidx.annotation.Keep

@Keep
interface MediaCallback {
    fun onError(exception: Exception?) {}
    fun onLoadMedia(media: List<*>?) {}
}
