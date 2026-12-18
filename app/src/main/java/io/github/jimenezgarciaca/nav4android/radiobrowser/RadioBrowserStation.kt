package io.github.jimenezgarciaca.nav4android.radiobrowser

import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName

@Keep
class RadioBrowserStation {
    @JvmField
    @SerializedName("stationuuid")
    var stationUuid: String? = null

    @JvmField
    var name: String? = null

    @JvmField
    var url: String? = null

    @JvmField
    @SerializedName("url_resolved")
    var urlResolved: String? = null

    @JvmField
    var homepage: String? = null

    @JvmField
    var favicon: String? = null

    @JvmField
    var tags: String? = null

    @JvmField
    var country: String? = null

    @JvmField
    @SerializedName("countrycode")
    var countryCode: String? = null

    @JvmField
    var language: String? = null

    @JvmField
    var codec: String? = null

    @JvmField
    var bitrate: Int = 0

    @JvmField
    @SerializedName("clickcount")
    var clickCount: Int = 0

    @JvmField
    @SerializedName("votes")
    var votes: Int = 0
}
