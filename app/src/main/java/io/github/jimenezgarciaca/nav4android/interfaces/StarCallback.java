package io.github.jimenezgarciaca.nav4android.interfaces;

import androidx.annotation.Keep;

@Keep
public interface StarCallback {
    default void onError() {}
    default void onSuccess() {}

    default void onRefused() {}
}
