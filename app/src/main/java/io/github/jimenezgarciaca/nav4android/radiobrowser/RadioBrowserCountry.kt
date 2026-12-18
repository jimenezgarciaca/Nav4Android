package io.github.jimenezgarciaca.nav4android.radiobrowser

import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName

@Keep
class RadioBrowserCountry {
    @JvmField
    var name: String? = null

    @JvmField
    @SerializedName("iso_3166_1")
    var isoCode: String? = null

    @JvmField
    @SerializedName("stationcount")
    var stationCount: Int = 0
}
