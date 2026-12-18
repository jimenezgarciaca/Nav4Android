package io.github.jimenezgarciaca.nav4android.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.scheduler.Requirements
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository
import io.github.jimenezgarciaca.nav4android.service.DownloaderManager
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import okhttp3.OkHttpClient
import java.io.File
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.IntConsumer

@UnstableApi
object DownloadUtil {
    private const val TAG = "DownloadUtil"

    const val DOWNLOAD_NOTIFICATION_CHANNEL_ID = "download_channel"

    private const val STREAMING_CACHE_CONTENT_DIRECTORY = "streaming_cache"
    private const val DOWNLOAD_CONTENT_DIRECTORY = "downloads"

    // Almacenamiento (0 interno, 1 tarjeta SD) con el que se abrió la caché de descargas. El servicio
    // de Media3 guarda su gestor de descargas para toda la vida del proceso, así que un cambio de
    // ajuste solo se aplica en el siguiente arranque; entonces se vacía el sitio viejo.
    private const val APPLIED_STORAGE_KEY = "download_storage_applied"
    private const val STORAGE_INTERNAL = 0
    private const val STORAGE_SD_CARD = 1
    private const val TRASH_PREFIX = DOWNLOAD_CONTENT_DIRECTORY + "_old_"

    private val STORAGE_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor()

    private var httpDataSourceFactory: DataSource.Factory? = null
    private var databaseProvider: DatabaseProvider? = null
    private var streamingCacheDirectory: File? = null
    private var downloadDirectory: File? = null
    private var downloadStorage = STORAGE_INTERNAL

    // Se pidió la tarjeta SD pero no estaba al arrancar el proceso.
    private var sdCardMissing = false
    private var downloadCache: Cache? = null
    private var streamingCache: SimpleCache? = null
    private var downloadManager: DownloadManager? = null
    private var downloaderManager: DownloaderManager? = null

    @JvmStatic
    fun useExtensionRenderers(): Boolean = true

    @JvmStatic
    @Synchronized
    fun getHttpDataSourceFactory(): DataSource.Factory {
        httpDataSourceFactory?.let { return it }
        val cookieManager = CookieManager()
        cookieManager.setCookiePolicy(CookiePolicy.ACCEPT_ORIGINAL_SERVER)
        CookieHandler.setDefault(cookieManager)
        val serverHttpFactory: DataSource.Factory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
        // Requests to the signed-in server that need its custom headers go through OkHttp,
        // which re-checks the host on every redirect; see CustomHeadersDataSource.
        val routed = CustomHeadersDataSource.Factory(
            serverHttpFactory,
            OkHttpDataSource.Factory(buildCustomHeadersHttpClient()),
        ) { url -> ServerHeaders.getHeadersForActiveServer(url).isNotEmpty() }
        val factory = ResolvingDataSource.Factory(routed) { withServerAuth(it) }
        httpDataSourceFactory = factory
        return factory
    }

    /**
     * Las descargas se piden y se guardan sin credenciales (DownloaderManager): aquí se completa la
     * petición con las de la sesión actual. Solo para la API del servidor con sesión iniciada y
     * solo si la dirección no las trae ya (el streaming las lleva puestas).
     */
    @VisibleForTesting
    @JvmStatic
    fun withServerAuth(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        val scheme = uri.scheme
        if (!"http".equals(scheme, ignoreCase = true) && !"https".equals(scheme, ignoreCase = true)) return dataSpec
        val path = uri.path
        if (path == null || !path.contains("/rest/") || uri.getQueryParameter("u") != null) return dataSpec
        val server = Preferences.getServer()
        val url = uri.toString()
        if (server == null || !CustomHeaders.isServerOrigin(url, listOf(server))) return dataSpec
        val withAuth = App.getSubsonicClientInstance(false).withAuth(url) ?: return dataSpec
        return dataSpec.withUri(Uri.parse(withAuth))
    }

    /**
     * The OkHttp client behind [CustomHeadersDataSource], with the same timeouts as
     * [DefaultHttpDataSource] and the client certificate, if one is set up.
     */
    private fun buildCustomHeadersHttpClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(DefaultHttpDataSource.DEFAULT_CONNECT_TIMEOUT_MILLIS.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(DefaultHttpDataSource.DEFAULT_READ_TIMEOUT_MILLIS.toLong(), TimeUnit.MILLISECONDS)
            .addNetworkInterceptor(ServerHeaders.createInterceptor())
        ClientCertManager.sslSocketFactory?.let {
            builder.sslSocketFactory(it, ClientCertManager.trustManager)
        }
        return builder.build()
    }

    @JvmStatic
    @Synchronized
    fun getHttpDataSourceFactoryForRadio(): DataSource.Factory {
        val cookieManager = CookieManager()
        cookieManager.setCookiePolicy(CookiePolicy.ACCEPT_ORIGINAL_SERVER)
        CookieHandler.setDefault(cookieManager)

        // Create a factory with ICY metadata support for radio streams
        val defaultRequestProperties = mapOf(
            "Icy-MetaData" to "1",
            "User-Agent" to "Nav4Android/1.0",
        )

        return DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(defaultRequestProperties)
    }

    @JvmStatic
    @Synchronized
    fun getUpstreamDataSourceFactory(context: Context): DataSource.Factory {
        val upstreamFactory = DefaultDataSource.Factory(context, getHttpDataSourceFactory())
        return buildReadOnlyCacheDataSource(upstreamFactory, getDownloadCache(context))
    }

    @JvmStatic
    @Synchronized
    fun getUpstreamDataSourceFactoryForRadio(context: Context): DataSource.Factory {
        val upstreamFactory = DefaultDataSource.Factory(context, getHttpDataSourceFactoryForRadio())
        return buildReadOnlyCacheDataSource(upstreamFactory, getDownloadCache(context))
    }

    @JvmStatic
    @Synchronized
    fun getCacheDataSourceFactory(context: Context): DataSource.Factory {
        val streamCacheFactory = CacheDataSource.Factory()
            .setCache(getStreamingCache(context))
            .setCacheKeyFactory(StreamingCacheKeyFactory())
            .setUpstreamDataSourceFactory(getUpstreamDataSourceFactory(context))

        val resolvingFactory = ResolvingDataSource.Factory(
            StreamingCacheDataSource.Factory(streamCacheFactory)
        ) { dataSpec ->
            dataSpec.buildUpon()
                .setFlags(dataSpec.flags and DataSpec.FLAG_DONT_CACHE_IF_LENGTH_UNKNOWN.inv())
                .build()
        }
        return buildReadOnlyCacheDataSource(resolvingFactory, getDownloadCache(context))
    }

    @JvmStatic
    @Synchronized
    fun getDownloadManager(context: Context): DownloadManager {
        ensureDownloadManagerInitialized(context)
        return downloadManager!!
    }

    @JvmStatic
    @Synchronized
    fun getDownloadTracker(context: Context): DownloaderManager {
        ensureDownloadManagerInitialized(context)
        return downloaderManager!!
    }

    @Synchronized
    private fun getDownloadCache(context: Context): Cache {
        downloadCache?.let { return it }
        val downloadContentDirectory = File(getDownloadDirectory(context), DOWNLOAD_CONTENT_DIRECTORY)
        val cache = SimpleCache(downloadContentDirectory, NoOpCacheEvictor(), getDatabaseProvider(context))
        downloadCache = cache
        return cache
    }

    @Synchronized
    private fun getStreamingCache(context: Context): SimpleCache {
        streamingCache?.let { return it }
        val directory = File(getStreamingCacheDirectory(context), STREAMING_CACHE_CONTENT_DIRECTORY)
        val cache = SimpleCache(
            directory,
            LeastRecentlyUsedCacheEvictor(Preferences.getStreamingCacheSize() * 1024 * 1024),
            getDatabaseProvider(context)
        )
        streamingCache = cache
        return cache
    }

    @Synchronized
    private fun ensureDownloadManagerInitialized(context: Context) {
        if (downloadManager != null) return

        // Antes de abrir la caché: así se sabe en qué almacenamiento queda.
        getDownloadDirectory(context)
        val storageChanged = takeStorageChange(context)

        val manager = DownloadManager(
            context,
            getDatabaseProvider(context),
            getDownloadCache(context),
            getHttpDataSourceFactory(),
            Executors.newFixedThreadPool(6)
        )

        if (Preferences.isDownloadWifiOnly()) {
            manager.requirements = Requirements(Requirements.NETWORK_UNMETERED)
        }

        if (storageChanged) {
            // Lo que el índice tenía está en el almacenamiento viejo, que se vacía aparte.
            manager.removeAllDownloads()
            DownloadRepository().deleteInternal()
        }

        downloadManager = manager
        downloaderManager = DownloaderManager(context, manager, !storageChanged)
    }

    /**
     * True si este arranque abre la caché en otro almacenamiento que el anterior. Mueve la carpeta
     * vieja a la papelera (rápido, en el hilo que llame) y la borra en segundo plano.
     */
    private fun takeStorageChange(context: Context): Boolean {
        if (sdCardMissing) return false
        val preferences = App.getInstance().preferences
        val applied = preferences.getInt(APPLIED_STORAGE_KEY, downloadStorage)
        if (!preferences.contains(APPLIED_STORAGE_KEY) || applied != downloadStorage) {
            preferences.edit().putInt(APPLIED_STORAGE_KEY, downloadStorage).apply()
        }
        val changed = applied != downloadStorage

        val external = context.getExternalFilesDirs(null)
        val roots = ArrayList<File>()
        if (external.isNotEmpty()) external[0]?.let { roots.add(it) }
        if (external.size > 1) external[1]?.let { roots.add(it) }
        roots.add(context.filesDir)

        val provider = getDatabaseProvider(context)
        for (root in roots) {
            if (changed && root != downloadDirectory) {
                val old = File(root, DOWNLOAD_CONTENT_DIRECTORY)
                if (old.exists()) {
                    old.renameTo(File(root, TRASH_PREFIX + System.currentTimeMillis()))
                }
            }
            // También lo que dejara a medias un arranque anterior que no llegó a terminar el borrado.
            val leftovers = root.listFiles { _, name -> name.startsWith(TRASH_PREFIX) } ?: continue
            for (trash in leftovers) {
                STORAGE_EXECUTOR.execute {
                    try {
                        SimpleCache.delete(trash, provider)
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "Could not delete the old download storage", e)
                    }
                }
            }
        }
        return changed
    }

    @Synchronized
    private fun getDatabaseProvider(context: Context): DatabaseProvider {
        databaseProvider?.let { return it }
        val provider = StandaloneDatabaseProvider(context)
        databaseProvider = provider
        return provider
    }

    @Synchronized
    private fun getStreamingCacheDirectory(context: Context): File {
        streamingCacheDirectory?.let { return it }
        var directory: File? = context.getExternalFilesDirs(null)[0]
        // workaround for crdroid degoogled android 16 sometimes unable to write to the
        // default external files dir, fall back to internal dir if we can't write
        if (directory == null || !directory.canWrite()) directory = context.filesDir
        streamingCacheDirectory = directory
        return directory!!
    }

    /**
     * True si el almacenamiento pedido no es el que usa este proceso (cambio pendiente de reiniciar,
     * o tarjeta SD ausente). Mientras tanto no se descarga: lo descargado iría a un sitio que al
     * reiniciar se vacía o se deja de usar.
     */
    @JvmStatic
    @Synchronized
    fun isStorageChangePending(context: Context): Boolean {
        ensureDownloadManagerInitialized(context)
        val requested = if (Preferences.getDownloadStoragePreference() == 1) STORAGE_SD_CARD else STORAGE_INTERNAL
        return requested != downloadStorage
    }

    /** La tarjeta SD, o null si el móvil no tiene o no está montada. */
    @JvmStatic
    fun getSdCardDirectory(context: Context): File? {
        val external = context.getExternalFilesDirs(null)
        return if (external.size > 1) external[1] else null
    }

    @Synchronized
    private fun getDownloadDirectory(context: Context): File {
        downloadDirectory?.let { return it }

        if (Preferences.getDownloadStoragePreference() == 1) {
            val sdCard = getSdCardDirectory(context)
            if (sdCard != null) {
                downloadDirectory = sdCard
                downloadStorage = STORAGE_SD_CARD
                return sdCard
            }
            // La tarjeta puede tardar en montarse: esta sesión usa interno, pero no se
            // guarda ni cuenta como cambio (si no, se borrarían las descargas de la SD).
            sdCardMissing = true
        }

        var directory: File? = context.getExternalFilesDirs(null)[0]
        // workaround for crdroid degoogled android 16 sometimes unable to write to the
        // default external files dir, fall back to internal dir if we can't write
        if (directory == null || !directory.canWrite()) directory = context.filesDir
        downloadDirectory = directory
        downloadStorage = STORAGE_INTERNAL
        return directory!!
    }

    private fun buildReadOnlyCacheDataSource(upstreamFactory: DataSource.Factory, cache: Cache): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /**
     * Quita de la caché de descargas lo que quede sin entrada en el índice. Solo esa caché: la de
     * streaming sigue en uso. Fuera del hilo principal y sin el candado de la clase.
     */
    @JvmStatic
    fun clearDownloadCacheAsync(context: Context) {
        val cache = getDownloadCache(context.applicationContext)
        STORAGE_EXECUTOR.execute {
            for (key in ArrayList(cache.keys)) {
                cache.removeResource(key)
            }
        }
    }

    /**
     * Usa una carpeta propia para las descargas. Las internas que hubiera se quedan y se pueden
     * quitar desde Descargas o con "Eliminar todo". Única ruta para Ajustes y para Descargas.
     */
    @JvmStatic
    fun useDownloadDirectory(context: Context, uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (e: SecurityException) {
            // Sin permiso persistente vale hasta reiniciar el móvil; mejor eso que nada.
            Log.w(TAG, "Could not persist access to the download folder", e)
        }
        // 2 solo desde interno: con la tarjeta SD se queda en 1 para no cambiar de sitio las descargas internas.
        if (Preferences.getDownloadStoragePreference() != 1) Preferences.setDownloadStoragePreference(2)
        Preferences.setDownloadDirectoryUri(uri.toString())
        ExternalAudioReader.refreshCache()
    }

    /** Deja la carpeta propia; las descargas internas siguen donde estaban. */
    @JvmStatic
    fun clearDownloadDirectory() {
        Preferences.setDownloadDirectoryUri(null)
        if (Preferences.getDownloadStoragePreference() == 2) Preferences.setDownloadStoragePreference(0)
        ExternalAudioReader.refreshCache()
    }

    /**
     * Queues the tracks neither on the device nor already asked for. Reports on the main thread how
     * many reached the download service, or a negative number when every start was refused. Call on
     * the main thread.
     */
    @JvmStatic
    fun downloadMissing(
        context: Context,
        songs: List<Child>,
        playlistId: String?,
        playlistName: String?,
        onQueued: IntConsumer,
    ) {
        // A playlist can list the same track twice.
        val byId = LinkedHashMap<String, Child>()
        for (song in songs) byId.putIfAbsent(song.id, song)
        val appContext = context.applicationContext
        val main = Handler(Looper.getMainLooper())

        if (Preferences.getDownloadDirectoryUri() == null) {
            val manager = getDownloadTracker(context)
            val missing = byId.values.filter { !manager.isDownloaded(it.id) && !manager.isRequested(it.id) }
            val sent = manager.download(
                MappingUtil.mapDownloads(missing),
                missing.map { child ->
                    Download(child).apply {
                        this.playlistId = playlistId
                        this.playlistName = playlistName
                    }
                }
            )
            onQueued.accept(if (sent == 0 && missing.isNotEmpty()) -1 else sent)
        } else {
            // The folder index only builds off main. Until its first build every track reads as
            // missing, and the writer's own size check is what keeps a file already there from
            // being written again.
            Thread {
                ExternalAudioReader.ensureCache()
                val missing = byId.values.filter {
                    ExternalAudioReader.getUri(it) == null && !ExternalAudioWriter.isPending(it.id)
                }
                missing.forEach { ExternalAudioWriter.downloadToUserDirectory(appContext, it, playlistId, playlistName) }
                main.post { onQueued.accept(missing.size) }
            }.start()
        }
    }
}
