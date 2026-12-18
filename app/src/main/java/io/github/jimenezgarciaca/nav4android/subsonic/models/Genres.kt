package io.github.jimenezgarciaca.nav4android.subsonic.models

import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName

@Keep
class Genres {
    @SerializedName("genre")
    var genres: List<Genre>? = null
}