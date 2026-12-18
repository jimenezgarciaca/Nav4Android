package io.github.jimenezgarciaca.nav4android.subsonic.base

import androidx.annotation.Keep
import io.github.jimenezgarciaca.nav4android.subsonic.models.ResponseStatus
import io.github.jimenezgarciaca.nav4android.subsonic.models.SubsonicResponse
import com.google.gson.annotations.SerializedName

@Keep
class ApiResponse {
    @SerializedName("subsonic-response")
    var subsonicResponse: SubsonicResponse = SubsonicResponse().apply {
        status = ResponseStatus.FAILED
    }
}