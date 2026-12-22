package io.github.jimenezgarciaca.nav4android

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.preference.PreferenceManager
import cat.ereza.customactivityoncrash.config.CaocConfig
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.helper.ThemeHelper
import io.github.jimenezgarciaca.nav4android.model.Server
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.repository.RadioRepository
import io.github.jimenezgarciaca.nav4android.subsonic.RetrofitClient
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic
import io.github.jimenezgarciaca.nav4android.subsonic.SubsonicPreferences
import io.github.jimenezgarciaca.nav4android.ui.crash.CrashActivity
import io.github.jimenezgarciaca.nav4android.util.ClientCertManager
import io.github.jimenezgarciaca.nav4android.util.CredentialCipher
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.util.StartupTrace

class App : Application() {
    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        StartupTrace.init(this)
        StartupTrace.mark("App.onCreate inicio")
        CaocConfig.Builder.create()
            .backgroundMode(CaocConfig.BACKGROUND_MODE_SHOW_CUSTOM)
            .enabled(true)
            .showErrorDetails(true)
            .showRestartButton(true)
            .logErrorOnRestart(true)
            .trackActivities(false)
            .minTimeBetweenCrashesMs(3000)
            .errorDrawable(R.drawable.ui_crash)
            .restartActivity(null)
            .errorActivity(CrashActivity::class.java)
            .eventListener(null)
            .customCrashDataCollector(null)
            .apply()
        // Sin ajuste de tema: siempre el modo claro u oscuro del sistema.
        ThemeHelper.applyTheme(ThemeHelper.DEFAULT_MODE)
        instance = App()
        context = applicationContext
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(applicationContext)
        Preferences.migrateSimplifiedSettings(applicationContext)
        Preferences.cleanObsoleteKeys()
        // Room no se toca en el hilo principal.
        Thread({ encryptLegacyServerSecrets() }, "encrypt-server-secrets").start()
        ClientCertManager.setupSslSocketFactory(applicationContext)
        StartupTrace.mark("App.onCreate fin")
    }

    val preferences: SharedPreferences
        get() = sharedPreferences ?: PreferenceManager.getDefaultSharedPreferences(getContext()).also { sharedPreferences = it }

    companion object {
        private var instance: App? = null
        private var context: Context? = null
        @Volatile private var subsonic: Subsonic? = null
        private var sharedPreferences: SharedPreferences? = null

        // Como antes: una instancia propia solo para leer las preferencias; el contexto es el de la aplicación.
        @JvmStatic
        fun getInstance(): App = instance ?: App().also { instance = it }

        @JvmStatic
        fun getContext(): Context = context ?: getInstance()

        // Lo piden a la vez la interfaz, el servicio y los hilos de Glide: con volatile y el bloqueo
        // ninguno se queda con un cliente a medio construir ni con el de la sesión anterior.
        @JvmStatic
        fun getSubsonicClientInstance(override: Boolean): Subsonic {
            val client = subsonic
            if (client != null && !override) return client
            synchronized(App::class.java) {
                if (subsonic == null || override) subsonic = buildSubsonicClient()
                return subsonic!!
            }
        }

        /** Para un servidor con el que aún no hay sesión, antes de guardar nada de él. */
        @JvmStatic
        fun getSubsonicClientInstance(server: Server): Subsonic {
            val preferences = SubsonicPreferences()
            preferences.serverUrl = server.address
            preferences.username = server.username
            preferences.setAuthentication(CredentialCipher.decrypt(server.password), null, null)
            return Subsonic(preferences)
        }

        /**
         * Única forma de iniciar sesión. Borra el token y la sal guardados (si no, ganaban a la
         * contraseña nueva) y lo que se sabía del servidor anterior antes de rehacer el cliente.
         */
        @JvmStatic
        fun signIn(server: Server) {
            if (server.serverId != Preferences.getServerId()) clearAccountCaches()
            writeSession(server.serverId, server.address, server.username,
                CredentialCipher.decrypt(server.password),
                emptyToNull(server.clientCert),
                emptyToNull(CredentialCipher.decrypt(server.customHeaders)))
        }

        /** Cierra la sesión: sin servidor ni credenciales, y el cliente rehecho sin ellos. */
        @JvmStatic
        fun signOut() {
            clearAccountCaches()
            writeSession(null, null, null, null, null, null)
            RetrofitClient.evictCache()
        }

        private fun writeSession(serverId: String?, server: String?, user: String?, password: String?,
                                 clientCert: String?, customHeaders: String?) {
            Preferences.setServerId(serverId)
            Preferences.setServer(server)
            Preferences.setUser(user)
            Preferences.setPassword(password)
            Preferences.setToken(null)
            Preferences.setSalt(null)
            Preferences.setClientCert(clientCert)
            Preferences.setCustomHeaders(customHeaders)
            // Se vuelven a averiguar con el ping y la petición de extensiones del inicio de sesión.
            Preferences.setOpenSubsonic(false)
            Preferences.setOpenSubsonicExtensions(emptyList())
            getSubsonicClientInstance(true)
        }

        /**
         * Servidores guardados antes de cifrar sus secretos o con la contraseña en claro activada:
         * se reescriben una vez cifrados y sin esa opción, que ya no existe.
         */
        private fun encryptLegacyServerSecrets() {
            try {
                val dao = AppDatabase.getInstance().serverDao()
                for (server in dao.getAllSync()) {
                    if (CredentialCipher.isEncrypted(server.password) &&
                        CredentialCipher.isEncrypted(server.customHeaders) && !server.isLowSecurity) continue
                    val password = CredentialCipher.encrypt(server.password)
                    dao.update(Server(server.serverId, server.serverName, server.username,
                        password ?: "", server.address, server.localAddress,
                        server.timestamp, false, server.clientCert,
                        CredentialCipher.encrypt(server.customHeaders)))
                }
            } catch (e: Exception) {
                Log.w("App", "No se pudieron cifrar los secretos de los servidores guardados", e)
            }
        }

        // Datos de la cuenta anterior que no deben verse con otra.
        private fun clearAccountCaches() {
            FavoriteRegistry.clear()
            PlaylistRepository.resetKeptSync()
            RadioRepository.clearServerStations()
        }

        private fun emptyToNull(value: String?): String? = value?.takeIf { it.isNotBlank() }

        private fun buildSubsonicClient(): Subsonic {
            val preferences = SubsonicPreferences()
            preferences.serverUrl = Preferences.getServer()
            preferences.username = Preferences.getUser()
            preferences.setAuthentication(Preferences.getPassword(), Preferences.getToken(), Preferences.getSalt())
            preferences.authentication?.let { auth ->
                auth.password?.let { Preferences.setPassword(it) }
                auth.token?.let { Preferences.setToken(it) }
                auth.salt?.let { Preferences.setSalt(it) }
            }
            return Subsonic(preferences)
        }
    }
}
