package io.github.jimenezgarciaca.nav4android.subsonic.base;

import androidx.annotation.NonNull;

public class Version {

    private static final String VERSION_PATTERN = "\\d+(\\.\\d+)*";
    private final String versionString;

    public static Version of(String versionString) {
        return new Version(versionString);
    }

    private Version(String versionString) {
        if (versionString == null || !versionString.matches(VERSION_PATTERN)) {
            throw new IllegalArgumentException("Invalid version format");
        }
        this.versionString = versionString;
    }

    public String getVersionString() {
        return versionString;
    }

    @NonNull
    @Override
    public String toString() {
        return versionString;
    }
}