package io.github.jimenezgarciaca.nav4android.subsonic.base

class Version private constructor(val versionString: String) {

    override fun toString(): String = versionString

    companion object {
        private val VERSION_PATTERN = Regex("\\d+(\\.\\d+)*")

        @JvmStatic
        fun of(versionString: String?): Version {
            if (versionString == null || !VERSION_PATTERN.matches(versionString)) {
                throw IllegalArgumentException("Invalid version format")
            }
            return Version(versionString)
        }
    }
}
