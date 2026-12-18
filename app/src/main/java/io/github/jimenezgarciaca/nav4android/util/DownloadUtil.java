package io.github.jimenezgarciaca.nav4android.util;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.database.DatabaseProvider;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.ResolvingDataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.datasource.cache.Cache;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.NoOpCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import androidx.media3.exoplayer.offline.DownloadManager;
import androidx.media3.exoplayer.scheduler.Requirements;

import io.github.jimenezgarciaca.nav4android.App;
import io.github.jimenezgarciaca.nav4android.model.Download;
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository;
import io.github.jimenezgarciaca.nav4android.service.DownloaderManager;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;

import java.io.File;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;

@UnstableApi
public final class DownloadUtil {
    private static final String TAG = "DownloadUtil";

    public static final String DOWNLOAD_NOTIFICATION_CHANNEL_ID = "download_channel";

    private static final String STREAMING_CACHE_CONTENT_DIRECTORY = "streaming_cache";
    private static final String DOWNLOAD_CONTENT_DIRECTORY = "downloads";

    // Almacenamiento (0 interno, 1 tarjeta SD) con el que se abrió la caché de descargas. El servicio
    // de Media3 guarda su gestor de descargas para toda la vida del proceso, así que un cambio de
    // ajuste solo se aplica en el siguiente arranque; entonces se vacía el sitio viejo.
    private static final String APPLIED_STORAGE_KEY = "download_storage_applied";
    private static final int STORAGE_INTERNAL = 0;
    private static final int STORAGE_SD_CARD = 1;
    private static final String TRASH_PREFIX = DOWNLOAD_CONTENT_DIRECTORY + "_old_";

    private static final ExecutorService STORAGE_EXECUTOR = Executors.newSingleThreadExecutor();

    private static DataSource.Factory httpDataSourceFactory;
    private static DatabaseProvider databaseProvider;
    private static File streamingCacheDirectory;
    private static File downloadDirectory;
    private static int downloadStorage = STORAGE_INTERNAL;
    // Se pidió la tarjeta SD pero no estaba al arrancar el proceso.
    private static boolean sdCardMissing = false;
    private static Cache downloadCache;
    private static SimpleCache streamingCache;
    private static DownloadManager downloadManager;
    private static DownloaderManager downloaderManager;

    public static boolean useExtensionRenderers() {
        return true;
    }

    public static synchronized DataSource.Factory getHttpDataSourceFactory() {
        if (httpDataSourceFactory == null) {
            CookieManager cookieManager = new CookieManager();
            cookieManager.setCookiePolicy(CookiePolicy.ACCEPT_ORIGINAL_SERVER);
            CookieHandler.setDefault(cookieManager);
            DataSource.Factory serverHttpFactory = new DefaultHttpDataSource
                    .Factory()
                    .setAllowCrossProtocolRedirects(true);
            // Requests to the signed-in server that need its custom headers go through OkHttp,
            // which re-checks the host on every redirect; see CustomHeadersDataSource.
            DataSource.Factory routed = new CustomHeadersDataSource.Factory(
                    serverHttpFactory,
                    new OkHttpDataSource.Factory(buildCustomHeadersHttpClient()),
                    url -> !ServerHeaders.getHeadersForActiveServer(url).isEmpty());
            httpDataSourceFactory = new ResolvingDataSource.Factory(routed, DownloadUtil::withServerAuth);
        }

        return httpDataSourceFactory;
    }

    /**
     * Las descargas se piden y se guardan sin credenciales (DownloaderManager): aquí se completa la
     * petición con las de la sesión actual. Solo para la API del servidor con sesión iniciada y
     * solo si la dirección no las trae ya (el streaming las lleva puestas).
     */
    static DataSpec withServerAuth(DataSpec dataSpec) {
        Uri uri = dataSpec.uri;
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return dataSpec;
        String path = uri.getPath();
        if (path == null || !path.contains("/rest/") || uri.getQueryParameter("u") != null) return dataSpec;
        String server = Preferences.getServer();
        String url = uri.toString();
        if (server == null || !CustomHeaders.isServerOrigin(url, Collections.singletonList(server))) return dataSpec;
        return dataSpec.withUri(Uri.parse(App.getSubsonicClientInstance(false).withAuth(url)));
    }

    /**
     * The OkHttp client behind {@link CustomHeadersDataSource}, with the same timeouts as
     * {@link DefaultHttpDataSource} and the client certificate, if one is set up.
     */
    private static OkHttpClient buildCustomHeadersHttpClient() {
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .connectTimeout(DefaultHttpDataSource.DEFAULT_CONNECT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                .readTimeout(DefaultHttpDataSource.DEFAULT_READ_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                .addNetworkInterceptor(ServerHeaders.createInterceptor());
        if (ClientCertManager.INSTANCE.getSslSocketFactory() != null) {
            builder.sslSocketFactory(ClientCertManager.INSTANCE.getSslSocketFactory(),
                    ClientCertManager.INSTANCE.getTrustManager());
        }
        return builder.build();
    }

    public static synchronized DataSource.Factory getHttpDataSourceFactoryForRadio() {
        CookieManager cookieManager = new CookieManager();
        cookieManager.setCookiePolicy(CookiePolicy.ACCEPT_ORIGINAL_SERVER);
        CookieHandler.setDefault(cookieManager);

        // Create a factory with ICY metadata support for radio streams
        Map<String, String> defaultRequestProperties = new HashMap<>();
        defaultRequestProperties.put("Icy-MetaData", "1");
        defaultRequestProperties.put("User-Agent", "Nav4Android/1.0");

        return new DefaultHttpDataSource
                .Factory()
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(defaultRequestProperties);
    }

    public static synchronized DataSource.Factory getUpstreamDataSourceFactory(Context context) {
        DefaultDataSource.Factory upstreamFactory = new DefaultDataSource.Factory(context, getHttpDataSourceFactory());
        return buildReadOnlyCacheDataSource(upstreamFactory, getDownloadCache(context));
    }

    public static synchronized DataSource.Factory getUpstreamDataSourceFactoryForRadio(Context context) {
        DefaultDataSource.Factory upstreamFactory = new DefaultDataSource.Factory(context, getHttpDataSourceFactoryForRadio());
        return buildReadOnlyCacheDataSource(upstreamFactory, getDownloadCache(context));
    }

    public static synchronized DataSource.Factory getCacheDataSourceFactory(Context context) {
        CacheDataSource.Factory streamCacheFactory = new CacheDataSource.Factory()
                .setCache(getStreamingCache(context))
                .setCacheKeyFactory(new StreamingCacheKeyFactory())
                .setUpstreamDataSourceFactory(getUpstreamDataSourceFactory(context));

        ResolvingDataSource.Factory resolvingFactory = new ResolvingDataSource.Factory(
                new StreamingCacheDataSource.Factory(streamCacheFactory),
                dataSpec -> {
                    DataSpec.Builder builder = dataSpec.buildUpon();
                    builder.setFlags(dataSpec.flags & ~DataSpec.FLAG_DONT_CACHE_IF_LENGTH_UNKNOWN);
                    return builder.build();
                }
        );
        return buildReadOnlyCacheDataSource(resolvingFactory, getDownloadCache(context));
    }

    public static synchronized DownloadManager getDownloadManager(Context context) {
        ensureDownloadManagerInitialized(context);
        return downloadManager;
    }

    public static synchronized DownloaderManager getDownloadTracker(Context context) {
        ensureDownloadManagerInitialized(context);
        return downloaderManager;
    }

    private static synchronized Cache getDownloadCache(Context context) {
        if (downloadCache == null) {
            File downloadContentDirectory = new File(getDownloadDirectory(context), DOWNLOAD_CONTENT_DIRECTORY);
            downloadCache = new SimpleCache(downloadContentDirectory, new NoOpCacheEvictor(), getDatabaseProvider(context));
        }

        return downloadCache;
    }

    private static synchronized SimpleCache getStreamingCache(Context context) {
        if (streamingCache == null) {
            File streamingCacheDirectory = new File(getStreamingCacheDirectory(context), STREAMING_CACHE_CONTENT_DIRECTORY);

            streamingCache = new SimpleCache(
                    streamingCacheDirectory,
                    new LeastRecentlyUsedCacheEvictor(Preferences.getStreamingCacheSize() * 1024 * 1024),
                    getDatabaseProvider(context)
            );
        }

        return streamingCache;
    }

    private static synchronized void ensureDownloadManagerInitialized(Context context) {
        if (downloadManager == null) {
            // Antes de abrir la caché: así se sabe en qué almacenamiento queda.
            getDownloadDirectory(context);
            boolean storageChanged = takeStorageChange(context);

            downloadManager = new DownloadManager(
                    context,
                    getDatabaseProvider(context),
                    getDownloadCache(context),
                    getHttpDataSourceFactory(),
                    Executors.newFixedThreadPool(6)
            );

            if (Preferences.isDownloadWifiOnly()) {
                downloadManager.setRequirements(new Requirements(Requirements.NETWORK_UNMETERED));
            }

            if (storageChanged) {
                // Lo que el índice tenía está en el almacenamiento viejo, que se vacía aparte.
                downloadManager.removeAllDownloads();
                new DownloadRepository().deleteInternal();
            }

            downloaderManager = new DownloaderManager(context, downloadManager, !storageChanged);
        }
    }

    /**
     * True si este arranque abre la caché en otro almacenamiento que el anterior. Mueve la carpeta
     * vieja a la papelera (rápido, en el hilo que llame) y la borra en segundo plano.
     */
    private static boolean takeStorageChange(Context context) {
        if (sdCardMissing) return false;
        SharedPreferences preferences = App.getInstance().getPreferences();
        int applied = preferences.getInt(APPLIED_STORAGE_KEY, downloadStorage);
        if (!preferences.contains(APPLIED_STORAGE_KEY) || applied != downloadStorage) {
            preferences.edit().putInt(APPLIED_STORAGE_KEY, downloadStorage).apply();
        }
        boolean changed = applied != downloadStorage;

        File[] external = context.getExternalFilesDirs(null);
        List<File> roots = new ArrayList<>();
        if (external.length > 0 && external[0] != null) roots.add(external[0]);
        if (external.length > 1 && external[1] != null) roots.add(external[1]);
        roots.add(context.getFilesDir());

        DatabaseProvider provider = getDatabaseProvider(context);
        for (File root : roots) {
            if (changed && !root.equals(downloadDirectory)) {
                File old = new File(root, DOWNLOAD_CONTENT_DIRECTORY);
                if (old.exists()) {
                    old.renameTo(new File(root, TRASH_PREFIX + System.currentTimeMillis()));
                }
            }
            // También lo que dejara a medias un arranque anterior que no llegó a terminar el borrado.
            File[] leftovers = root.listFiles((dir, name) -> name.startsWith(TRASH_PREFIX));
            if (leftovers == null) continue;
            for (File trash : leftovers) {
                STORAGE_EXECUTOR.execute(() -> {
                    try {
                        SimpleCache.delete(trash, provider);
                    } catch (RuntimeException e) {
                        Log.w(TAG, "Could not delete the old download storage", e);
                    }
                });
            }
        }
        return changed;
    }

    private static synchronized DatabaseProvider getDatabaseProvider(Context context) {
        if (databaseProvider == null) {
            databaseProvider = new StandaloneDatabaseProvider(context);
        }

        return databaseProvider;
    }

    private static synchronized File getStreamingCacheDirectory(Context context) {
        if (streamingCacheDirectory == null) {
            streamingCacheDirectory = context.getExternalFilesDirs(null)[0];
            // workaround for crdroid degoogled android 16 sometimes unable to write to the
            // default external files dir, fall back to internal dir if we can't write
            if (streamingCacheDirectory == null || !streamingCacheDirectory.canWrite()) {
                streamingCacheDirectory = context.getFilesDir();
            }
        }

        return streamingCacheDirectory;
    }

    /**
     * True si el almacenamiento pedido no es el que usa este proceso (cambio pendiente de reiniciar,
     * o tarjeta SD ausente). Mientras tanto no se descarga: lo descargado iría a un sitio que al
     * reiniciar se vacía o se deja de usar.
     */
    public static synchronized boolean isStorageChangePending(Context context) {
        ensureDownloadManagerInitialized(context);
        int requested = Preferences.getDownloadStoragePreference() == 1 ? STORAGE_SD_CARD : STORAGE_INTERNAL;
        return requested != downloadStorage;
    }

    /** La tarjeta SD, o null si el móvil no tiene o no está montada. */
    @Nullable
    public static File getSdCardDirectory(Context context) {
        File[] external = context.getExternalFilesDirs(null);
        return external.length > 1 ? external[1] : null;
    }

    private static synchronized File getDownloadDirectory(Context context) {
        if (downloadDirectory == null) {
            if (Preferences.getDownloadStoragePreference() == 1) {
                File sdCard = getSdCardDirectory(context);
                if (sdCard != null) {
                    downloadDirectory = sdCard;
                    downloadStorage = STORAGE_SD_CARD;
                } else {
                    // La tarjeta puede tardar en montarse: esta sesión usa interno, pero no se
                    // guarda ni cuenta como cambio (si no, se borrarían las descargas de la SD).
                    sdCardMissing = true;
                }
            }

            if (downloadDirectory == null) {
                downloadDirectory = context.getExternalFilesDirs(null)[0];
                // workaround for crdroid degoogled android 16 sometimes unable to write to the
                // default external files dir, fall back to internal dir if we can't write
                if (downloadDirectory == null || !downloadDirectory.canWrite()) {
                    downloadDirectory = context.getFilesDir();
                }
                downloadStorage = STORAGE_INTERNAL;
            }
        }

        return downloadDirectory;
    }

    private static CacheDataSource.Factory buildReadOnlyCacheDataSource(DataSource.Factory upstreamFactory, Cache cache) {
        return new CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setCacheWriteDataSinkFactory(null)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);
    }

    /**
     * Quita de la caché de descargas lo que quede sin entrada en el índice. Solo esa caché: la de
     * streaming sigue en uso. Fuera del hilo principal y sin el candado de la clase.
     */
    public static void clearDownloadCacheAsync(Context context) {
        Cache cache = getDownloadCache(context.getApplicationContext());
        STORAGE_EXECUTOR.execute(() -> {
            for (String key : new ArrayList<>(cache.getKeys())) {
                cache.removeResource(key);
            }
        });
    }

    /**
     * Usa una carpeta propia para las descargas. Las internas que hubiera se quedan y se pueden
     * quitar desde Descargas o con "Eliminar todo". Única ruta para Ajustes y para Descargas.
     */
    public static void useDownloadDirectory(Context context, Uri uri) {
        try {
            context.getContentResolver().takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException e) {
            // Sin permiso persistente vale hasta reiniciar el móvil; mejor eso que nada.
            Log.w(TAG, "Could not persist access to the download folder", e);
        }
        // 2 solo desde interno: con la tarjeta SD se queda en 1 para no cambiar de sitio las descargas internas.
        if (Preferences.getDownloadStoragePreference() != 1) Preferences.setDownloadStoragePreference(2);
        Preferences.setDownloadDirectoryUri(uri.toString());
        ExternalAudioReader.refreshCache();
    }

    /** Deja la carpeta propia; las descargas internas siguen donde estaban. */
    public static void clearDownloadDirectory() {
        Preferences.setDownloadDirectoryUri(null);
        if (Preferences.getDownloadStoragePreference() == 2) Preferences.setDownloadStoragePreference(0);
        ExternalAudioReader.refreshCache();
    }

    /**
     * Queues the tracks neither on the device nor already asked for. Reports on the main thread how
     * many reached the download service, or a negative number when every start was refused. Call on the main thread.
     */
    public static void downloadMissing(Context context, List<Child> songs, String playlistId, String playlistName, IntConsumer onQueued) {
        // A playlist can list the same track twice.
        Map<String, Child> byId = new LinkedHashMap<>();
        for (Child song : songs) byId.putIfAbsent(song.getId(), song);
        Context appContext = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());

        if (Preferences.getDownloadDirectoryUri() == null) {
            DownloaderManager manager = getDownloadTracker(context);
            List<Child> missing = byId.values().stream()
                    .filter(song -> !manager.isDownloaded(song.getId()) && !manager.isRequested(song.getId()))
                    .collect(Collectors.toList());
            int sent = manager.download(
                    MappingUtil.mapDownloads(missing),
                    missing.stream().map(child -> {
                        Download toDownload = new Download(child);
                        toDownload.setPlaylistId(playlistId);
                        toDownload.setPlaylistName(playlistName);
                        return toDownload;
                    }).collect(Collectors.toList())
            );
            onQueued.accept(sent == 0 && !missing.isEmpty() ? -1 : sent);
        } else {
            // The folder index only builds off main. Until its first build every track reads as missing,
            // and the writer's own size check is what keeps a file already there from being written again.
            new Thread(() -> {
                ExternalAudioReader.ensureCache();
                List<Child> missing = byId.values().stream()
                        .filter(song -> ExternalAudioReader.getUri(song) == null && !ExternalAudioWriter.isPending(song.getId()))
                        .collect(Collectors.toList());
                missing.forEach(child -> ExternalAudioWriter.downloadToUserDirectory(appContext, child, playlistId, playlistName));
                main.post(() -> onQueued.accept(missing.size()));
            }).start();
        }
    }
}
