package com.eddyizm.tempus.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.eddyizm.tempus.R
import com.eddyizm.tempus.repository.AutomotiveRepository
import com.eddyizm.tempus.repository.SimilarRadio
import com.eddyizm.tempus.subsonic.models.InternetRadioStation
import com.eddyizm.tempus.ui.activity.MainActivity
import com.eddyizm.tempus.util.Constants
import com.eddyizm.tempus.util.ConstantsAA
import com.eddyizm.tempus.util.MappingUtil
import com.eddyizm.tempus.util.Preferences
import com.eddyizm.tempus.util.StartupTrace
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import java.util.concurrent.Callable
import java.util.concurrent.Executors

private const val TAG = "MediaLibrarySessionCallback"

// Listas de canciones mostradas en Android Auto, por nodo y de la más antigua a la más
// reciente. Al tocar una canción se reproduce la lista de la que forma parte.
private const val MAX_CACHED_SOURCES = 4
private val queueSources = LinkedHashMap<String, List<MediaItem>>()

// Hilo para resolver la cola de Android Auto sin bloquear el hilo principal.
private val queueExecutor = Executors.newSingleThreadExecutor()

@UnstableApi
class MediaLibrarySessionCallback(
    context: Context,
    service: BaseMediaService,
    private val automotiveRepository: AutomotiveRepository
) : BaseSessionCallback(context, service) {
    init {
        MediaBrowserTree.initialize(context, automotiveRepository)
    }

    // ─────────────────────────────────────────────────────────────
    // Android Auto — browse
    // ─────────────────────────────────────────────────────────────

    override fun onGetLibraryRoot(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<MediaItem>> {
        Log.d(TAG, "onGetLibraryRoot Start pkg=${browser.packageName}")
        StartupTrace.mark("onGetLibraryRoot ${browser.packageName}")
        // La raíz no puede fallar: sin ella Android Auto no se conecta. Sin sesión, el aviso
        // llega con sus hijos (onGetChildren).
        MediaBrowserTree.buildTree()
        return Futures.immediateFuture(LibraryResult.ofItem(MediaBrowserTree.getRootItem(), params))
    }

    override fun onGetChildren(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        Log.d(TAG, "onGetChildren parentId = $parentId")

        // Sin servidor o sin credenciales, cada pestaña fallaría contra la dirección de relleno:
        // se avisa de que hay que iniciar sesión, en la raíz y en cualquier otro nodo (Android Auto
        // puede pedir un nodo guardado sin pasar por la raíz).
        if (!hasSession()) return Futures.immediateFuture(loginRequired())

        return Futures.transform(
            MediaBrowserTree.getChildren(parentId),
            { result -> rememberSource(parentId, result) },
            MoreExecutors.directExecutor()
        )
    }

    // Mismo criterio que MainActivity para saber si hay sesión iniciada.
    // Token y sal primero: leer la contraseña la descifra.
    private fun hasSession(): Boolean =
        !Preferences.getServer().isNullOrBlank() &&
            ((Preferences.getToken() != null && Preferences.getSalt() != null) || Preferences.getPassword() != null)

    // Error de sesión: Android Auto muestra el mensaje y un botón que abre la aplicación.
    private fun loginRequired(): LibraryResult<ImmutableList<MediaItem>> {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val extras = Bundle().apply {
            putString(
                MediaConstants.EXTRAS_KEY_ERROR_RESOLUTION_ACTION_LABEL_COMPAT,
                context.getString(R.string.menu_login_button)
            )
            putParcelable(
                MediaConstants.EXTRAS_KEY_ERROR_RESOLUTION_ACTION_INTENT_COMPAT,
                PendingIntent.getActivity(
                    context, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
        return LibraryResult.ofError(
            SessionError(
                SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED,
                context.getString(R.string.aa_login_required),
                extras
            )
        )
    }

    // Las canciones de la lista llevan su nodo en parent_id (Android Auto devuelve los extras al
    // tocar una) y la lista se guarda para reproducirla entera desde la canción tocada.
    private fun rememberSource(
        parentId: String,
        result: LibraryResult<ImmutableList<MediaItem>>
    ): LibraryResult<ImmutableList<MediaItem>> {
        val items = result.value ?: return result
        if (items.none { isSourceSong(it) }) return result

        val key = ConstantsAA.QUEUE_CACHED_SOURCE + parentId
        val tagged = items.map { if (isSourceSong(it)) withParentId(it, key) else it }
        synchronized(queueSources) {
            queueSources.remove(key)
            queueSources[key] = tagged.filter { hasUri(it) }
            while (queueSources.size > MAX_CACHED_SOURCES) queueSources.remove(queueSources.keys.first())
        }
        return LibraryResult.ofItemList(tagged, result.params)
    }

    private fun isSourceSong(item: MediaItem): Boolean =
        item.mediaMetadata.extras?.getString("parent_id") == ConstantsAA.QUEUE_CACHED_SOURCE

    private fun withParentId(item: MediaItem, parentId: String): MediaItem {
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle()).apply { putString("parent_id", parentId) }
        return item.buildUpon()
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
            .setRequestMetadata(item.requestMetadata.buildUpon().setExtras(extras).build())
            .build()
    }

    // Lista mostrada que contiene la canción: la de su nodo y, si no, la más reciente.
    private fun cachedSourceOf(item: MediaItem, parentId: String?): List<MediaItem>? =
        synchronized(queueSources) {
            val contains = { list: List<MediaItem> -> list.any { it.mediaId == item.mediaId } }
            parentId?.let { queueSources[it] }?.takeIf(contains)
                ?: queueSources.values.toList().asReversed().firstOrNull(contains)
        }

    // ─────────────────────────────────────────────────────────────
    // Android Auto — queue resolution
    // ─────────────────────────────────────────────────────────────

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        requestedItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        Log.d(TAG, "onSetMediaItems")
        val mediaItems = fromController(controller, requestedItems)
        val firstItem = mediaItems.firstOrNull()
            ?: return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)

        Log.d(TAG, "mediaId = ${firstItem.mediaId}, startIndex = $startIndex, startPositionMs = $startPositionMs")

        // "Ok Google, pon …": llega un elemento sin id ni dirección, con la búsqueda (vacía o
        // ausente si solo se pide música).
        if (mediaItems.size == 1 && firstItem.mediaId.isEmpty() && !hasUri(firstItem) &&
            firstItem.requestMetadata.mediaUri == null
        ) {
            return playFromSearch(mediaSession, controller, firstItem.requestMetadata.searchQuery.orEmpty())
        }

        // La radio ocupa la lista entera; el servicio guarda la cola de canciones (RadioQueueHolder)
        // y la tabla de la cola no se toca.
        if (isRadio(firstItem)) {
            return super.onSetMediaItems(mediaSession, controller, mediaItems, 0, 0)
        }

        // Restauraciones: la lista ya viene ordenada y con sus partes. Solo las hace esta app.
        if (isOwnApp(controller) && QueueOps.isArranged(mediaItems)) {
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex, startPositionMs)
            )
        }

        return arrange(mediaSession, resolveQueue(firstItem, mediaItems), startPositionMs) { resolved ->
            // La aplicación manda la lista entera y el índice elegido; Android Auto manda solo
            // el elemento pulsado y aquí se recupera la lista de la que forma parte.
            if (mediaItems.size > 1) {
                startIndex.coerceIn(0, resolved.size - 1)
            } else {
                resolved.indexOfFirst { it.mediaId == firstItem.mediaId }.coerceAtLeast(0)
            }
        }
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        requestedItems: List<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        Log.d(TAG, "onAddMediaItems")
        val mediaItems = fromController(controller, requestedItems)
        val firstItem = mediaItems.firstOrNull() ?: return Futures.immediateFuture(mediaItems)

        if (isRadio(firstItem)) {
            Log.d(TAG, "Radio")
            return resolveRadio(firstItem, isOwnApp(controller))
        }

        // Añadir no cambia de origen: cada elemento se resuelve por sí solo.
        return resolveEach(mediaItems)
    }

    // Coloca un origen nuevo respetando lo añadido a mano (QueueOps lee el reproductor: hilo principal).
    private fun arrange(
        session: MediaSession,
        items: ListenableFuture<List<MediaItem>>,
        startPositionMs: Long,
        startOf: (List<MediaItem>) -> Int
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
        Futures.transform(
            items,
            { resolved ->
                val (arranged, arrangedStart) =
                    QueueOps.arrangeNewContext(session.player, resolved, startOf(resolved))
                MediaSession.MediaItemsWithStartPosition(arranged, arrangedStart, startPositionMs)
            },
            ContextCompat.getMainExecutor(context)
        )

    private fun isRadio(item: MediaItem): Boolean {
        return item.mediaId.startsWith("ir-") ||
                item.mediaMetadata.extras?.getString("type", "") == Constants.MEDIA_TYPE_RADIO ||
                item.requestMetadata.extras?.getString("type", "") == Constants.MEDIA_TYPE_RADIO
    }

    private fun isOwnApp(controller: MediaSession.ControllerInfo): Boolean =
        controller.packageName == context.packageName

    /**
     * Las direcciones solo se aceptan de esta aplicación. De otro mando (Android Auto, el sistema)
     * el elemento se resuelve por su id: así nadie hace reproducir una dirección propia, ni un
     * file:// ni un equipo de la red local.
     */
    private fun fromController(controller: MediaSession.ControllerInfo, items: List<MediaItem>): List<MediaItem> =
        if (isOwnApp(controller)) items else items.map { it.buildUpon().setUri(null as Uri?).build() }

    private fun hasUri(item: MediaItem): Boolean =
        item.localConfiguration?.uri?.toString()?.isNotEmpty() == true

    private fun parentIdOf(item: MediaItem): String? =
        (item.requestMetadata.extras ?: item.mediaMetadata.extras)?.getString("parent_id")

    // Una lista vacía haría que Media3 vaciara la cola; con un fallo la cola se conserva.
    private fun nonEmpty(future: ListenableFuture<List<MediaItem>>): ListenableFuture<List<MediaItem>> =
        Futures.transform(
            future,
            { items ->
                if (items.isNullOrEmpty()) throw NoSuchElementException("Nada que reproducir")
                items
            },
            MoreExecutors.directExecutor()
        )

    private fun resolveQueue(
        firstItem: MediaItem,
        mediaItems: List<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        Log.d(TAG, "Resolve queue for item")
        playAction(firstItem.mediaId)?.let { return it }
        return when {
            firstItem.mediaId.startsWith(ConstantsAA.INSTANTMIX_SOURCE) -> nonEmpty(similarRadio(firstItem))
            firstItem.mediaId.startsWith(ConstantsAA.MADE_FOR_YOU_SOURCE) -> nonEmpty(madeForYou(firstItem))
            // Android Auto: solo el elemento tocado, sin dirección.
            mediaItems.size == 1 && !hasUri(firstItem) -> {
                Log.d(TAG, "Source list for item ${firstItem.mediaId}")
                nonEmpty(Futures.submit(Callable { sourceListOf(firstItem) }, queueExecutor))
            }
            else -> resolveEach(mediaItems)
        }
    }

    /**
     * Elementos de Android Auto que suenan al tocarlos (álbumes de Inicio, mezclas, filas
     * "Reproducir" y "Aleatorio", géneros): la lista entera, en orden o barajada. Null si el id no
     * es de estos.
     */
    private fun playAction(id: String): ListenableFuture<List<MediaItem>>? {
        val repo = automotiveRepository
        fun after(prefix: String) = id.removePrefix(prefix)
        return when {
            id.startsWith(ConstantsAA.PLAY_ALBUM) -> songsOf(repo.getAlbumTracks(after(ConstantsAA.PLAY_ALBUM)))
            id.startsWith(ConstantsAA.SHUFFLE_ALBUM) -> shuffled(songsOf(repo.getAlbumTracks(after(ConstantsAA.SHUFFLE_ALBUM))))
            id.startsWith(ConstantsAA.PLAY_PLAYLIST) -> songsOf(repo.getPlaylistSongs(after(ConstantsAA.PLAY_PLAYLIST)))
            id.startsWith(ConstantsAA.SHUFFLE_PLAYLIST) -> shuffled(songsOf(repo.getPlaylistSongs(after(ConstantsAA.SHUFFLE_PLAYLIST))))
            id.startsWith(ConstantsAA.SHUFFLE_ARTIST) -> shuffled(songsOf(repo.getArtistSongs(after(ConstantsAA.SHUFFLE_ARTIST))))
            id.startsWith(ConstantsAA.SHUFFLE_GENRE) ->
                shuffled(songsOf(repo.getSongsByGenre(after(ConstantsAA.SHUFFLE_GENRE), ConstantsAA.DISCOVERY_SIZE)))
            id == ConstantsAA.SHUFFLE_STARRED ->
                titled(shuffled(songsOf(repo.getStarredSongs())), context.getString(R.string.home_mix_favorites_title))
            id == ConstantsAA.SHUFFLE_DOWNLOADS ->
                titled(shuffled(songsOf(repo.getDownloadedSongs())), context.getString(R.string.download_title_section))
            id == ConstantsAA.MIX_DISCOVERY ->
                titled(songsOf(repo.getRandomSongs(ConstantsAA.DISCOVERY_SIZE)), context.getString(R.string.home_mix_discovery_title))
            else -> null
        }
    }

    private fun shuffled(future: ListenableFuture<List<MediaItem>>): ListenableFuture<List<MediaItem>> =
        Futures.transform(future, { it.shuffled() }, MoreExecutors.directExecutor())

    // Nombre del origen en la cola ("Siguiente de: …").
    private fun titled(future: ListenableFuture<List<MediaItem>>, title: String): ListenableFuture<List<MediaItem>> =
        Futures.transform(
            future,
            { items -> items.mapIndexed { i, item -> if (i == 0) QueueSections.withContextTitle(item, title) else item } },
            MoreExecutors.directExecutor()
        )

    // Lo de la aplicación ya trae su dirección; lo demás se busca uno a uno, fuera del hilo
    // principal (consulta la base de datos).
    private fun resolveEach(mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> {
        if (mediaItems.all { hasUri(it) }) return Futures.immediateFuture(mediaItems)
        return nonEmpty(Futures.submit(Callable { mediaItems.mapNotNull { resolveItem(it) } }, queueExecutor))
    }

    // La lista de la que forma parte la canción tocada: la mostrada (memoria), la guardada en la
    // tabla de la sesión o, si no hay ninguna, la canción sola a partir de sus extras.
    private fun sourceListOf(item: MediaItem): List<MediaItem> {
        val parentId = parentIdOf(item)
        val fromBrowse = parentId?.startsWith(ConstantsAA.QUEUE_CACHED_SOURCE) == true
        if (fromBrowse) cachedSourceOf(item, parentId)?.let { return it }

        val timestamp = automotiveRepository.getSessionMediaItem(item.mediaId)?.timestamp
        if (timestamp != null) {
            val list = automotiveRepository.getMetadatas(timestamp)
            if (list.any { it.mediaId == item.mediaId }) return list
        }

        if (!fromBrowse) cachedSourceOf(item, null)?.let { return it }
        return listOfNotNull(songFromExtras(item))
    }

    private fun resolveItem(item: MediaItem): MediaItem? {
        if (hasUri(item)) return item
        cachedSourceOf(item, parentIdOf(item))?.firstOrNull { it.mediaId == item.mediaId }?.let { return it }
        val row = automotiveRepository.getSessionMediaItem(item.mediaId)
        if (row != null) {
            try {
                return row.getMediaItem()
            } catch (e: Exception) {
                Log.w(TAG, "Fila de la sesión no reproducible: ${item.mediaId}")
            }
        }
        return songFromExtras(item)
    }

    // Android Auto devuelve los extras de la canción tocada: bastan para reproducirla sola.
    private fun songFromExtras(item: MediaItem): MediaItem? {
        val extras = item.requestMetadata.extras ?: return null
        if (extras.getString("type") != Constants.MEDIA_TYPE_MUSIC || extras.getString("id") == null) return null
        val child = MappingUtil.mapToChild(
            MediaItem.Builder()
                .setMediaId(item.mediaId)
                .setMediaMetadata(MediaMetadata.Builder().setExtras(extras).build())
                .build()
        ) ?: return null
        return try {
            MappingUtil.mapMediaItem(child)
        } catch (e: Exception) {
            null
        }
    }

    private fun similarRadio(firstItem: MediaItem): ListenableFuture<List<MediaItem>> {
        Log.d(TAG, "Similar radio for ${firstItem.mediaId}")

        // La mezcla de artista de Android Auto es la misma radio de música parecida que
        // la de la aplicación: se amplía sola desde el artista (BaseMediaService).
        val artistId = firstItem.mediaId.removePrefix(ConstantsAA.INSTANTMIX_SOURCE).substringAfter("]")
        // El nombre va en el campo de artista del elemento (el título es "Radio"); si el coche no
        // lo devuelve, se toma de una canción suya.
        val given = SimilarRadio.Seed(
            Constants.SeedType.ARTIST, artistId, artistId, firstItem.mediaMetadata.artist?.toString()
        )
        val future = SettableFuture.create<List<MediaItem>>()
        SimilarRadio.first(given, null, emptySet()) { songs ->
            val seed = given.copy(title = SimilarRadio.artistName(given, songs))
            queueExecutor.execute {
                try {
                    automotiveRepository.setChildrenMetadata(songs)
                    val items = MappingUtil.mapMediaItems(songs).toMutableList()
                    if (items.isNotEmpty()) {
                        val title = context.getString(R.string.radio_title, seed.title ?: "")
                        items[0] = QueueSections.withRadioSeed(
                            QueueSections.withContextTitle(items[0], title), seed.encode()
                        )
                    }
                    future.set(items)
                } catch (e: Exception) {
                    future.setException(e)
                }
            }
        }
        return future
    }

    private fun madeForYou(firstItem: MediaItem): ListenableFuture<List<MediaItem>> {
        Log.d(TAG, "Fetching MadeForYou for ${firstItem.mediaId}")

        val withoutPrefix = firstItem.mediaId.removePrefix(ConstantsAA.MADE_FOR_YOU_SOURCE)
        val countStr = withoutPrefix.substringAfter("[").substringBefore("]")
        val mixType = withoutPrefix.substringAfter("]")
        val count = countStr.toIntOrNull() ?: ConstantsAA.NUMBER_OF_TRACKS_IN_SMALL_MIX

        // connect handle
        MediaServiceExtensionRegistry.handler = TracksChangedExtension(automotiveRepository)

        return Futures.transform(
            automotiveRepository.getMadeForYou(mixType, count),
            { result -> result.value ?: emptyList() },
            MoreExecutors.directExecutor()
        )
    }

    // Emisora tocada: su dirección viene en los extras (o en la tabla de la sesión), sin depender
    // de que el servidor responda. Sin dirección, fallo: no se carga un elemento que no suena.
    // La dirección de la emisora solo se toma del elemento si lo manda esta app; si no, de la
    // emisora guardada con ese id.
    private fun resolveRadio(item: MediaItem, fromOwnApp: Boolean): ListenableFuture<List<MediaItem>> {
        if (fromOwnApp && hasUri(item)) return Futures.immediateFuture(listOf(item))
        return Futures.submit(Callable {
            val station = (if (fromOwnApp) radioFromExtras(item) else null) ?: radioFromSession(item.mediaId)
                ?: throw NoSuchElementException("Emisora sin dirección: ${item.mediaId}")
            listOf(MappingUtil.mapInternetRadioStation(station))
        }, queueExecutor)
    }

    private fun radioFromExtras(item: MediaItem): InternetRadioStation? {
        val extras = item.requestMetadata.extras ?: item.mediaMetadata.extras ?: return null
        val uri = extras.getString("uri")?.takeIf { it.isNotBlank() } ?: return null
        return InternetRadioStation(
            id = extras.getString("id") ?: item.mediaId,
            name = extras.getString("stationName") ?: extras.getString("title"),
            streamUrl = uri,
            homePageUrl = extras.getString("homepageUrl"),
            coverArt = extras.getString("coverArtId")
        )
    }

    private fun radioFromSession(id: String): InternetRadioStation? {
        val row = automotiveRepository.getSessionMediaItem(id) ?: return null
        if (row.type != Constants.MEDIA_TYPE_RADIO || row.streamUrl.isNullOrBlank()) return null
        return row.toInternetRadioStation()
    }

    // ─────────────────────────────────────────────────────────────
    // Android Auto — voice search ("Ok Google, pon …")
    // ─────────────────────────────────────────────────────────────

    private fun playFromSearch(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        query: String
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        Log.d(TAG, "Voice search: '$query'")
        if (!hasSession()) {
            return Futures.immediateFailedFuture(IllegalStateException("Sin sesión iniciada"))
        }
        if (query.isBlank()) {
            // "Pon música": la cola guardada y, si no hay, canciones al azar.
            return Futures.catchingAsync(
                onPlaybackResumption(session, controller, /* isForPlayback = */ true),
                Throwable::class.java,
                { randomQueue(session) },
                ContextCompat.getMainExecutor(context)
            )
        }
        return arrange(session, songsOf(automotiveRepository.searchSongs(query)), C.TIME_UNSET) { 0 }
    }

    private fun randomQueue(session: MediaSession): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
        arrange(
            session,
            songsOf(automotiveRepository.getRandomSongs(ConstantsAA.MAX_SHUFFLE_ITEMS)),
            C.TIME_UNSET
        ) { 0 }

    // Canciones reproducibles de un resultado (las que tienen dirección); sin ninguna, fallo.
    private fun songsOf(
        future: ListenableFuture<LibraryResult<ImmutableList<MediaItem>>>
    ): ListenableFuture<List<MediaItem>> =
        nonEmpty(
            Futures.transform(
                future,
                { result -> result.value?.filter { hasUri(it) }.orEmpty() },
                MoreExecutors.directExecutor()
            )
        )

    // ─────────────────────────────────────────────────────────────
    // Android Auto — search
    // ─────────────────────────────────────────────────────────────

    override fun onSearch(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<Void>> {
        session.notifySearchResultChanged(browser, query, 60, params)
        return Futures.immediateFuture(LibraryResult.ofVoid())
    }

    override fun onGetSearchResult(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        if (!hasSession()) return Futures.immediateFuture(loginRequired())
        return MediaBrowserTree.search(query)
    }
}
