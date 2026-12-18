package io.github.jimenezgarciaca.nav4android.subsonic

import io.github.jimenezgarciaca.nav4android.subsonic.utils.StringUtil
import java.util.UUID

class SubsonicPreferences {
    var serverUrl: String? = null
    var username: String? = null
    val clientName: String = "Nav4Android"
    var authentication: SubsonicAuthentication? = null
        private set

    // Siempre token y sal: el token guardado (se borra en cada inicio de sesión, así que es de
    // esta contraseña) o uno nuevo. La opción de mandar la contraseña en claro (p=) se quitó en la
    // fase 7: iba en cada dirección, también en las de audio y carátulas.
    fun setAuthentication(password: String?, token: String?, salt: String?) {
        if (token != null && salt != null) {
            authentication = SubsonicAuthentication(token, salt)
        } else if (password != null) {
            authentication = SubsonicAuthentication(password)
        }
    }

    class SubsonicAuthentication {
        val password: String? = null
        var salt: String? = null
            private set
        var token: String? = null
            private set

        constructor(password: String) {
            update(password)
        }

        constructor(token: String, salt: String) {
            this.token = token
            this.salt = salt
        }

        private fun update(password: String) {
            val newSalt = UUID.randomUUID().toString()
            salt = newSalt
            token = StringUtil.tokenize(password + newSalt)
        }
    }
}
