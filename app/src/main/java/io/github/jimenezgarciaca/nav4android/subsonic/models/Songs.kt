package io.github.jimenezgarciaca.nav4android.subsonic.models

import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName

@Keep
class Songs {
    @SerializedName("song")
    var songs: List<Child>? = null
}