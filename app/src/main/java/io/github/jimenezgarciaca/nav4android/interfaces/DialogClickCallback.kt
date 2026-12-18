package io.github.jimenezgarciaca.nav4android.interfaces

import androidx.annotation.Keep

@Keep
interface DialogClickCallback {
    fun onPositiveClick() {}

    fun onNegativeClick() {}

    fun onNeutralClick() {}
}
