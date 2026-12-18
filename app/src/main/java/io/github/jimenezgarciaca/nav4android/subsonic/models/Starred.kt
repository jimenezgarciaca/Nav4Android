package io.github.jimenezgarciaca.nav4android.subsonic.models

import androidx.annotation.Keep

@Keep
class Starred {
    var artists: List<Artist>? = null
    var albums: List<Child>? = null
    var songs: List<Child>? = null
}