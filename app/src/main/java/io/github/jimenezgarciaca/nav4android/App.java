package io.github.jimenezgarciaca.nav4android;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.preference.PreferenceManager;

import io.github.jimenezgarciaca.nav4android.database.AppDatabase;
import io.github.jimenezgarciaca.nav4android.database.dao.ServerDao;
import io.github.jimenezgarciaca.nav4android.helper.ThemeHelper;
import io.github.jimenezgarciaca.nav4android.model.Server;
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository;
import io.github.jimenezgarciaca.nav4android.repository.RadioRepository;
import io.github.jimenezgarciaca.nav4android.subsonic.RetrofitClient;
import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic;
import io.github.jimenezgarciaca.nav4android.subsonic.SubsonicPreferences;
import io.github.jimenezgarciaca.nav4android.ui.crash.CrashActivity;
import io.github.jimenezgarciaca.nav4android.util.ClientCertManager;
import io.github.jimenezgarciaca.nav4android.util.CredentialCipher;
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry;
import io.github.jimenezgarciaca.nav4android.util.Preferences;
import io.github.jimenezgarciaca.nav4android.util.StartupTrace;

import java.util.Collections;
import java.util.Objects;

import cat.ereza.customactivityoncrash.config.CaocConfig;

public class App extends Application {
    private static App instance;
    private static Context context;
    private static volatile Subsonic subsonic;
    private static SharedPreferences preferences;

    @OptIn(markerClass = UnstableApi.class)
    @Override
    public void onCreate() {
        super.onCreate();
        StartupTrace.init(this);
        StartupTrace.mark("App.onCreate inicio");

        // Capture crash logs
        CaocConfig.Builder.create()
                .backgroundMode(CaocConfig.BACKGROUND_MODE_SHOW_CUSTOM) //default: CaocConfig.BACKGROUND_MODE_SHOW_CUSTOM
                .enabled(true) //default: true
                .showErrorDetails(true) //default: true
                .showRestartButton(true) //default: true
                .logErrorOnRestart(true) //default: true
                .trackActivities(false) //default: false
                .minTimeBetweenCrashesMs(3000) //default: 3000
                .errorDrawable(R.drawable.ui_crash) //default: bug image
                .restartActivity(null) //default: null (your app's launch activity)
                .errorActivity(CrashActivity.class) //default: null (default error activity)
                .eventListener(null) //default: null
                .customCrashDataCollector(null) //default: null
                .apply();

        // Sin ajuste de tema desde la fase 5: siempre el modo claro/oscuro del sistema.
        ThemeHelper.applyTheme(ThemeHelper.DEFAULT_MODE);

        instance = new App();
        context = getApplicationContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        Preferences.migrateSimplifiedSettings(context);
        Preferences.cleanObsoleteKeys();
        // Room no se toca en el hilo principal.
        new Thread(App::encryptLegacyServerSecrets, "encrypt-server-secrets").start();

        ClientCertManager.setupSslSocketFactory(context);
        StartupTrace.mark("App.onCreate fin");
    }

    public static App getInstance() {
        if (instance == null) {
            instance = new App();
        }

        return instance;
    }

    public static Context getContext() {
        if (context == null) {
            context = getInstance();
        }

        return context;
    }

    // Lo piden a la vez la interfaz, el servicio de reproducción y los hilos de Glide: con volatile y
    // el bloqueo ninguno se queda con un cliente a medio construir ni con el de la sesión anterior.
    public static Subsonic getSubsonicClientInstance(boolean override) {
        Subsonic client = subsonic;
        if (client != null && !override) return client;
        synchronized (App.class) {
            if (subsonic == null || override) subsonic = getSubsonicClient();
            return subsonic;
        }
    }

    // For a server the app is not signed in to, so it can be reached before anything about it is
    // written to the preferences.
    public static Subsonic getSubsonicClientInstance(Server server) {
        SubsonicPreferences preferences = new SubsonicPreferences();
        preferences.setServerUrl(server.getAddress());
        preferences.setUsername(server.getUsername());
        preferences.setAuthentication(CredentialCipher.decrypt(server.getPassword()), null, null);
        return new Subsonic(preferences);
    }

    /**
     * Única forma de iniciar sesión. Borra el token y la sal guardados (si no, ganaban a la
     * contraseña nueva y el token del servidor A se mandaba al B) y lo que se sabía del servidor
     * anterior antes de reconstruir el cliente.
     */
    public static void signIn(@NonNull Server server) {
        if (!Objects.equals(server.getServerId(), Preferences.getServerId())) clearAccountCaches();
        writeSession(server.getServerId(), server.getAddress(), server.getUsername(),
                CredentialCipher.decrypt(server.getPassword()),
                emptyToNull(server.getClientCert()),
                emptyToNull(CredentialCipher.decrypt(server.getCustomHeaders())));
    }

    /** Cierra la sesión: sin servidor ni credenciales, y el cliente reconstruido sin ellos. */
    public static void signOut() {
        clearAccountCaches();
        writeSession(null, null, null, null, null, null);
        RetrofitClient.evictCache();
    }

    private static void writeSession(String serverId, String server, String user, String password,
                                     String clientCert, String customHeaders) {
        Preferences.setServerId(serverId);
        Preferences.setServer(server);
        Preferences.setUser(user);
        Preferences.setPassword(password);
        Preferences.setToken(null);
        Preferences.setSalt(null);
        Preferences.setClientCert(clientCert);
        Preferences.setCustomHeaders(customHeaders);
        // Se vuelven a averiguar con el ping y la petición de extensiones del inicio de sesión.
        Preferences.setOpenSubsonic(false);
        Preferences.setOpenSubsonicExtensions(Collections.emptyList());
        getSubsonicClientInstance(true);
    }

    /**
     * Servidores guardados antes de cifrar sus secretos (contraseña de versiones antiguas, cabeceras
     * personalizadas) o con la contraseña en claro activada: se reescriben una vez cifrados y sin
     * esa opción, que ya no existe.
     */
    private static void encryptLegacyServerSecrets() {
        try {
            ServerDao dao = AppDatabase.getInstance().serverDao();
            for (Server server : dao.getAllSync()) {
                if (CredentialCipher.isEncrypted(server.getPassword())
                        && CredentialCipher.isEncrypted(server.getCustomHeaders())
                        && !server.isLowSecurity()) continue;
                String password = CredentialCipher.encrypt(server.getPassword());
                dao.update(new Server(server.getServerId(), server.getServerName(), server.getUsername(),
                        password != null ? password : "", server.getAddress(), server.getLocalAddress(),
                        server.getTimestamp(), false, server.getClientCert(),
                        CredentialCipher.encrypt(server.getCustomHeaders())));
            }
        } catch (Exception e) {
            Log.w("App", "No se pudieron cifrar los secretos de los servidores guardados", e);
        }
    }

    // Datos de la cuenta anterior que no deben verse con otra.
    private static void clearAccountCaches() {
        FavoriteRegistry.clear();
        PlaylistRepository.resetKeptSync();
        RadioRepository.clearServerStations();
    }

    @Nullable
    private static String emptyToNull(@Nullable String value) {
        return value == null || value.trim().isEmpty() ? null : value;
    }

    public SharedPreferences getPreferences() {
        if (preferences == null) {
            preferences = PreferenceManager.getDefaultSharedPreferences(context);
        }

        return preferences;
    }

    private static Subsonic getSubsonicClient() {
        SubsonicPreferences preferences = getSubsonicPreferences();

        if (preferences.getAuthentication() != null) {
            if (preferences.getAuthentication().getPassword() != null)
                Preferences.setPassword(preferences.getAuthentication().getPassword());
            if (preferences.getAuthentication().getToken() != null)
                Preferences.setToken(preferences.getAuthentication().getToken());
            if (preferences.getAuthentication().getSalt() != null)
                Preferences.setSalt(preferences.getAuthentication().getSalt());
        }

        return new Subsonic(preferences);
    }

    @NonNull
    private static SubsonicPreferences getSubsonicPreferences() {
        String server = Preferences.getServer();
        String username = Preferences.getUser();
        String password = Preferences.getPassword();
        String token = Preferences.getToken();
        String salt = Preferences.getSalt();

        SubsonicPreferences preferences = new SubsonicPreferences();
        preferences.setServerUrl(server);
        preferences.setUsername(username);
        preferences.setAuthentication(password, token, salt);

        return preferences;
    }
}
