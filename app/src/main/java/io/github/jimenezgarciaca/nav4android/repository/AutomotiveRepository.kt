package io.github.jimenezgarciaca.nav4android.repository

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.VisibleForTesting
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.BuildConfig
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.SessionMediaItem
import io.github.jimenezgarciaca.nav4android.provider.AlbumArtContentProvider
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.DiscTitle
import io.github.jimenezgarciaca.nav4android.subsonic.models.InternetRadioStation
import io.github.jimenezgarciaca.nav4android.subsonic.models.ResponseStatus
import io.github.jimenezgarciaca.nav4android.subsonic.models.SubsonicResponse
import io.github.jimenezgarciaca.nav4android.util.ConstantsAA
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

typealias BrowseItems = LibraryResult<ImmutableList<MediaItem>>

@UnstableApi
class AutomotiveRepository {
    private val sessionMediaItemDao = AppDatabase.getInstance().sessionMediaItemDao()

    private val client get() = App.getSubsonicClientInstance(false)

    // ─────────────────────────────────────────────────────────────
    // Respuestas
    // ─────────────────────────────────────────────────────────────

    /**
     * Respuesta de Subsonic para Android Auto. Todo camino termina el futuro (si no, Android Auto
     * se queda cargando): fallo de red, excepción; error del servidor, resultado de error; y una
     * excepción al procesar la respuesta, excepción.
     */
    private fun browse(
        call: Call<ApiResponse>,
        future: SettableFuture<BrowseItems>,
        onOk: (SubsonicResponse) -> Unit,
    ) {
        withTimeout(call).enqueue(object : Callback<ApiResponse> {
            override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                try {
                    val subsonicResponse = okResponseOrNull(response)
                    if (subsonicResponse != null) {
                        onOk(subsonicResponse)
                    } else {
                        future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
                    }
                } catch (e: RuntimeException) {
                    Log.e(TAG, "Respuesta de Subsonic no procesada", e)
                    future.setException(e)
                }
            }

            override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
                future.setException(t)
            }
        })
    }

    // ─────────────────────────────────────────────────────────────
    // Elementos
    // ─────────────────────────────────────────────────────────────

    private fun createArtist(artistName: String?, id: String, artistCoverArtId: String?): MediaItem {
        val mediaMetadata = MediaMetadata.Builder()
            .setTitle(artistName)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_ARTIST)
            .setArtworkUri(coverOrIcon(artistCoverArtId, R.drawable.ic_aa_artists))
            .setExtras(gridStyleExtras())
            .build()
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(mediaMetadata).setUri("").build()
    }

    private fun createAlbum(
        albumName: String?,
        artistName: String?,
        genre: String?,
        id: String,
        isPlayable: Boolean,
        albumCoverArtId: String?,
    ): MediaItem {
        val mediaMetadata = MediaMetadata.Builder()
            .setTitle(albumName)
            .setAlbumTitle(albumName)
            .setArtist(artistName)
            .setGenre(genre)
            .setIsBrowsable(!isPlayable)
            .setIsPlayable(isPlayable)
            .setMediaType(MediaMetadata.MEDIA_TYPE_ALBUM)
            .setArtworkUri(coverOrIcon(albumCoverArtId, R.drawable.ic_aa_albums))
            .build()
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(mediaMetadata).setUri("").build()
    }

    private fun createAlbums(albums: List<AlbumID3>, prefix: String): MutableList<MediaItem> =
        albums.mapTo(ArrayList()) {
            createAlbum(it.name, it.artist, it.genre, prefix + it.id, false, it.coverArtId)
        }

    // Canciones de una lista de Android Auto: se guardan en la tabla de la sesión (para
    // reconstruir la lista al tocar una) y se mapean fuera del hilo principal.
    private fun setSongs(
        future: SettableFuture<BrowseItems>,
        songs: List<Child>,
        groupByDisc: Boolean = false,
        discTitles: List<DiscTitle>? = null,
    ) {
        MAPPING_EXECUTOR.execute {
            try {
                future.set(songsResult(songs, groupByDisc, discTitles))
            } catch (e: RuntimeException) {
                future.setException(e)
            }
        }
    }

    private fun songsResult(songs: List<Child>, groupByDisc: Boolean, discTitles: List<DiscTitle>?): BrowseItems {
        setChildrenMetadata(songs)
        val mediaItems = mapSongs(songs, ConstantsAA.QUEUE_CACHED_SOURCE)
        if (groupByDisc) setMultiDiscTitleGrouping(App.getContext(), discTitles, mediaItems)
        return itemsResult(mediaItems)
    }

    // ─────────────────────────────────────────────────────────────
    // Listas
    // ─────────────────────────────────────────────────────────────

    fun getStarredSongs(): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        browse(client.albumSongListClient.getStarred2(), future) { response ->
            setSongs(future, firstItems(response.starred2?.songs.orEmpty(), ConstantsAA.MAX_ITEMS))
        }
        return future
    }

    fun getRandomSongs(count: Int): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        browse(client.albumSongListClient.getRandomSongs(count, null, null), future) { response ->
            setSongs(future, response.randomSongs?.songs.orEmpty())
        }
        return future
    }

    fun getDownloadedSongs(): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        MAPPING_EXECUTOR.execute {
            try {
                val downloads = AppDatabase.getInstance().downloadDao().getAllSync()
                future.set(songsResult(firstItems(downloads, ConstantsAA.MAX_ITEMS), false, null))
            } catch (e: Exception) {
                future.setException(e)
            }
        }
        return future
    }

    fun getPlaylists(prefix: String): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        browse(client.playlistClient.getPlaylists(), future) { response ->
            val playlists = firstItems(response.playlists?.playlists.orEmpty(), ConstantsAA.MAX_ITEMS)
            val mediaItems = playlists.map { playlist ->
                val mediaMetadata = MediaMetadata.Builder()
                    .setTitle(playlist.name)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                    .setArtworkUri(coverOrIcon(playlist.coverArtId, R.drawable.ic_aa_playlist))
                    .build()
                MediaItem.Builder()
                    .setMediaId(prefix + playlist.id)
                    .setMediaMetadata(mediaMetadata)
                    .setUri("")
                    .build()
            }
            future.set(itemsResult(mediaItems))
        }
        return future
    }

    fun getInternetRadioStations(): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        withTimeout(client.internetRadioClient.getInternetRadioStations()).enqueue(object : Callback<ApiResponse> {
            override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                // Las emisoras del servidor son opcionales: un servidor sin emisoras omite la
                // lista, y las añadidas en el móvil se muestran siempre.
                val serverStations = okResponseOrNull(response)?.internetRadioStations?.internetRadioStations.orEmpty()
                setRadioStations(future, serverStations, null)
            }

            override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
                // Sin servidor siguen las emisoras añadidas en el móvil.
                setRadioStations(future, emptyList(), t)
            }
        })
        return future
    }

    private fun setRadioStations(
        future: SettableFuture<BrowseItems>,
        serverStations: List<InternetRadioStation>,
        serverError: Throwable?,
    ) {
        MAPPING_EXECUTOR.execute {
            try {
                val localStations = AppDatabase.getInstance().internetRadioStationDao().getLocal()
                    .map { it.toInternetRadioStation() }
                if (serverError != null && localStations.isEmpty()) {
                    future.setException(serverError)
                    return@execute
                }

                val radioStations = mergeAndSortRadioStations(serverStations, localStations)
                val mediaItems = ArrayList<MediaItem>()
                for (radioStation in radioStations) {
                    try {
                        mediaItems.add(MappingUtil.mapInternetRadioStation(radioStation))
                    } catch (e: RuntimeException) {
                        // Una emisora sin dirección no impide mostrar el resto.
                        Log.w(TAG, "Emisora omitida")
                    }
                }
                setInternetRadioStationsMetadata(radioStations)
                future.set(itemsResult(mediaItems))
            } catch (e: RuntimeException) {
                future.setException(e)
            }
        }
    }

    fun getAlbumTracks(id: String?): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        browse(client.browsingClient.getAlbum(id), future) { response ->
            val album = response.album
            if (album == null) {
                setSongs(future, emptyList())
            } else {
                setSongs(future, album.songs.orEmpty(), true, album.discTitles)
            }
        }
        return future
    }

    fun getArtistAlbum(prefix: String, id: String?): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        browse(client.browsingClient.getArtist(id), future) { response ->
            val artist = response.artist
            val mediaItems = createAlbums(artist?.albums.orEmpty(), prefix)

            // Arriba, dos filas que suenan: la radio del artista (música parecida, se llena con
            // otros) y sus canciones al azar. Después, sus álbumes.
            if (artist != null) {
                val name = artist.name ?: ""
                mediaItems.add(0, createAction(
                    App.getContext().getString(R.string.home_mix_artist_title, name),
                    name,
                    ConstantsAA.INSTANTMIX_SOURCE + "[" + SimilarRadio.BATCH + "]" + id,
                    iconUri(R.drawable.ic_aa_action_radio),
                    true,
                ))
                mediaItems.add(1, createAction(
                    getString(R.string.aa_shuffle),
                    null,
                    ConstantsAA.SHUFFLE_ARTIST + id,
                    iconUri(R.drawable.ic_aa_action_shuffle),
                    true,
                ))
            }
            future.set(itemsResult(mediaItems))
        }
        return future
    }

    fun getPlaylistSongs(id: String?): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        browse(client.playlistClient.getPlaylist(id), future) { response ->
            setSongs(future, firstItems(response.playlist?.entries.orEmpty(), ConstantsAA.MAX_ITEMS))
        }
        return future
    }

    // ─────────────────────────────────────────────────────────────
    // Inicio, Biblioteca y filas de acción
    // ─────────────────────────────────────────────────────────────

    /** Elemento que suena al tocarlo; lo resuelve MediaLibrarySessionCallback por su id. */
    private fun createAction(title: String, subtitle: String?, id: String, artworkUri: Uri, listRow: Boolean): MediaItem {
        val mediaMetadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(subtitle)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
            .setArtworkUri(artworkUri)
            .build()
        val item = MediaItem.Builder().setMediaId(id).setMediaMetadata(mediaMetadata).setUri("").build()
        return if (listRow) asListRow(item) else item
    }

    /**
     * Antepone a una lista de canciones las filas "Reproducir" (si hay id) y "Aleatorio". Las filas
     * no llevan dirección: no entran en la lista guardada para reproducir desde una canción.
     */
    fun withActions(songs: ListenableFuture<BrowseItems>, playId: String?, shuffleId: String): ListenableFuture<BrowseItems> =
        Futures.transform<BrowseItems, BrowseItems>(songs, { result ->
            val value = result?.value
            if (result == null || value.isNullOrEmpty()) return@transform result
            val items = ArrayList<MediaItem>()
            if (playId != null) {
                items.add(createAction(getString(R.string.aa_play), null, playId, iconUri(R.drawable.ic_aa_action_play), true))
            }
            items.add(createAction(getString(R.string.aa_shuffle), null, shuffleId, iconUri(R.drawable.ic_aa_action_shuffle), true))
            items.addAll(value)
            LibraryResult.ofItemList(ImmutableList.copyOf(items), result.params)
        }, MoreExecutors.directExecutor())

    /**
     * Inicio, con las secciones del inicio del móvil: Seguir escuchando, Tus mezclas y Añadido
     * recientemente. Todo suena al tocarlo. Una sección que falla se omite; si fallan todas, error.
     */
    fun getHome(): ListenableFuture<BrowseItems> = onBrowseThread { future ->
        val recent = albumList("recent", ConstantsAA.HOME_ALBUMS_PER_SECTION)
        val frequent = albumList("frequent", ConstantsAA.NUMBER_OF_DISPLAYED_ALBUMS)
        val newest = albumList("newest", ConstantsAA.HOME_ALBUMS_PER_SECTION)
        if (recent == null && frequent == null && newest == null) {
            future.setException(IllegalStateException("Inicio: el servidor no responde"))
            return@onBrowseThread
        }

        val items = ArrayList<MediaItem>()
        val continueTitle = getString(R.string.aa_continue_listening)
        recent.orEmpty().forEach { items.add(withGroup(playableAlbum(it), continueTitle)) }

        val mixesTitle = getString(R.string.home_section_mixes)
        items.add(withGroup(createAction(getString(R.string.home_mix_favorites_title), null,
            ConstantsAA.SHUFFLE_STARRED, iconUri(R.drawable.ic_aa_lib_favorites), false), mixesTitle))
        items.add(withGroup(createAction(getString(R.string.home_mix_discovery_title), null,
            ConstantsAA.MIX_DISCOVERY, iconUri(R.drawable.ic_aa_mix_discovery), false), mixesTitle))
        for (album in artistMixSources(frequent, recent)) {
            val artist = album.artist ?: ""
            items.add(withGroup(createAction(
                App.getContext().getString(R.string.home_mix_artist_title, artist),
                artist,
                ConstantsAA.INSTANTMIX_SOURCE + "[" + SimilarRadio.BATCH + "]" + album.artistId,
                coverOrIcon(album.coverArtId, R.drawable.ic_aa_artists),
                false,
            ), mixesTitle))
        }

        val newestTitle = getString(R.string.home_title_recently_added)
        newest.orEmpty().forEach { items.add(withGroup(playableAlbum(it), newestTitle)) }

        future.set(itemsResult(items))
    }

    private fun playableAlbum(album: AlbumID3): MediaItem =
        createAlbum(album.name, album.artist, album.genre, ConstantsAA.PLAY_ALBUM + album.id, true, album.coverArtId)

    /** Artistas: favoritos arriba y después todos, agrupados por la letra del servidor. */
    fun getArtistsGrouped(prefix: String): ListenableFuture<BrowseItems> = onBrowseThread { future ->
        val starred = fetch(client.albumSongListClient.getStarred2())
        val all = fetch(client.browsingClient.getArtists())
        if (all == null) {
            future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
            return@onBrowseThread
        }

        val items = ArrayList<MediaItem>()
        val favorites = starred?.starred2?.artists.orEmpty()
            .sortedWith { a, b -> a.name.toString().compareTo(b.name.toString(), ignoreCase = true) }
        val favoritesTitle = getString(R.string.aa_favorites_group)
        for (artist in firstItems(favorites, ConstantsAA.MAX_ITEMS)) {
            items.add(withGroup(createArtist(artist.name, prefix + artist.id, artist.coverArtId), favoritesTitle))
        }

        var count = 0
        for (index in all.artists?.indices.orEmpty()) {
            for (artist in index.artists.orEmpty()) {
                if (count++ >= ConstantsAA.MAX_ITEMS) break
                // La letra la da el servidor (ya ordena y agrupa, con sus artículos ignorados).
                val letter = index.name?.takeIf { it.isNotEmpty() } ?: groupLetter(artist.name)
                items.add(withGroup(createArtist(artist.name, prefix + artist.id, artist.coverArtId), letter))
            }
        }
        future.set(itemsResult(items))
    }

    /** Álbumes: favoritos arriba y después todos de la A a la Z, agrupados por letra. */
    fun getAlbumsGrouped(prefix: String): ListenableFuture<BrowseItems> = onBrowseThread { future ->
        val starred = fetch(client.albumSongListClient.getStarred2())
        val all = albumList("alphabeticalByName", ConstantsAA.MAX_ITEMS)
        if (all == null) {
            future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
            return@onBrowseThread
        }

        val items = ArrayList<MediaItem>()
        val favoritesTitle = getString(R.string.aa_favorites_group)
        for (item in createAlbums(firstItems(starred?.starred2?.albums.orEmpty(), ConstantsAA.MAX_ITEMS), prefix)) {
            items.add(withGroup(item, favoritesTitle))
        }
        // Android Auto solo agrupa elementos seguidos: se ordena por letra y nombre aquí, por si el
        // orden del servidor (artículos, nombre de ordenación) separa una letra.
        val sorted = all.sortedWith { a, b ->
            val byLetter = groupLetter(sortKey(a)).compareTo(groupLetter(sortKey(b)))
            if (byLetter != 0) byLetter else sortKey(a).compareTo(sortKey(b), ignoreCase = true)
        }
        for (album in sorted) {
            items.add(withGroup(createAlbum(album.name, album.artist, album.genre,
                prefix + album.id, false, album.coverArtId), groupLetter(sortKey(album))))
        }
        future.set(itemsResult(items))
    }

    /** Canciones de un artista (hasta 20 álbumes), para su "Aleatorio". */
    fun getArtistSongs(artistId: String?): ListenableFuture<BrowseItems> = onBrowseThread { future ->
        val artist = fetch(client.browsingClient.getArtist(artistId))?.artist
        if (artist == null) {
            future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
            return@onBrowseThread
        }
        val songs = ArrayList<Child>()
        for (album in firstItems(artist.albums.orEmpty(), ConstantsAA.ARTIST_SHUFFLE_MAX_ALBUMS)) {
            songs.addAll(fetch(client.browsingClient.getAlbum(album.id))?.album?.songs.orEmpty())
        }
        future.set(songsResult(firstItems(songs, ConstantsAA.MAX_ITEMS), false, null))
    }

    // Pantallas que necesitan varias peticiones: se hacen seguidas en un único hilo.
    private fun onBrowseThread(work: (SettableFuture<BrowseItems>) -> Unit): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        BROWSE_EXECUTOR.execute {
            try {
                work(future)
            } catch (e: Exception) {
                future.setException(e)
            }
        }
        return future
    }

    // ─────────────────────────────────────────────────────────────
    // Búsqueda
    // ─────────────────────────────────────────────────────────────

    fun search(query: String?, albumPrefix: String, artistPrefix: String): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        browse(client.searchingClient.search3(query, 20, 0, 20, 0, 20, 0), future) { response ->
            val result = response.searchResult3
            MAPPING_EXECUTOR.execute {
                try {
                    val mediaItems = ArrayList<MediaItem>()
                    if (result != null) {
                        for (artist in result.artists.orEmpty()) {
                            mediaItems.add(createArtist(artist.name, artistPrefix + artist.id, artist.coverArtId))
                        }
                        mediaItems.addAll(createAlbums(result.albums.orEmpty(), albumPrefix))
                        val songs = result.songs.orEmpty()
                        setChildrenMetadata(songs)
                        mediaItems.addAll(mapSongs(songs, null))
                    }
                    future.set(itemsResult(mediaItems))
                } catch (e: RuntimeException) {
                    future.setException(e)
                }
            }
        }
        return future
    }

    /** Canciones para "Ok Google, pon …". */
    fun searchSongs(query: String?): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        browse(client.searchingClient.search3(query, VOICE_SEARCH_SONGS, 0, 0, 0, 0, 0), future) { response ->
            setSongs(future, response.searchResult3?.songs.orEmpty())
        }
        return future
    }

    // ─────────────────────────────────────────────────────────────
    // Géneros
    // ─────────────────────────────────────────────────────────────

    fun getGenres(prefix: String): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        browse(client.browsingClient.getGenres(), future) { response ->
            // Cada género suena al tocarlo: canciones suyas al azar.
            val mediaItems = response.genres?.genres.orEmpty()
                .mapNotNull { it.genre?.takeIf { name -> name.isNotEmpty() } }
                .sortedWith(String.CASE_INSENSITIVE_ORDER)
                .map { name -> createAction(name, null, prefix + name, iconUri(R.drawable.ic_aa_action_shuffle), true) }
            future.set(itemsResult(mediaItems))
        }
        return future
    }

    fun getSongsByGenre(genre: String?, count: Int): ListenableFuture<BrowseItems> {
        val future = SettableFuture.create<BrowseItems>()
        browse(client.albumSongListClient.getSongsByGenre(genre, count, 0), future) { response ->
            setSongs(future, response.songsByGenre?.songs.orEmpty())
        }
        return future
    }

    // ─────────────────────────────────────────────────────────────
    // Tabla de la sesión: lo mostrado en Android Auto, para resolver lo que se toca
    // ─────────────────────────────────────────────────────────────

    fun setChildrenMetadata(children: List<Child?>) {
        val timestamp = nextTimestamp()
        insertAll(children.filterNotNull().map { SessionMediaItem(it).apply { this.timestamp = timestamp } })
    }

    fun setInternetRadioStationsMetadata(internetRadioStations: List<InternetRadioStation>) {
        val timestamp = nextTimestamp()
        insertAll(internetRadioStations.map { SessionMediaItem(it).apply { this.timestamp = timestamp } })
    }

    private fun insertAll(sessionMediaItems: List<SessionMediaItem>) {
        if (sessionMediaItems.isEmpty()) return
        SESSION_DB_EXECUTOR.execute {
            try {
                sessionMediaItemDao.insertAll(sessionMediaItems)
            } catch (e: RuntimeException) {
                Log.w(TAG, "No se pudo guardar la lista de la sesión: " + e.message)
            }
        }
    }

    // Bloquea hasta tener la fila: no se llama desde el hilo principal.
    fun getSessionMediaItem(id: String?): SessionMediaItem? = querySession { sessionMediaItemDao.get(id) }

    // La lista guardada con esa marca, en su orden. No se llama desde el hilo principal.
    fun getMetadatas(timestamp: Long): List<MediaItem> {
        val sessionMediaItems = querySession { sessionMediaItemDao.get(timestamp) } ?: return ArrayList()
        val mediaItems = ArrayList<MediaItem>()
        for (sessionMediaItem in sessionMediaItems) {
            try {
                mediaItems.add(sessionMediaItem.getMediaItem())
            } catch (e: RuntimeException) {
                Log.w(TAG, "Fila de la sesión omitida")
            }
        }
        return mediaItems
    }

    fun deleteMetadata() {
        SESSION_DB_EXECUTOR.execute {
            try {
                sessionMediaItemDao.deleteAll()
            } catch (e: RuntimeException) {
                Log.w(TAG, "No se pudo vaciar la tabla de la sesión: " + e.message)
            }
        }
    }

    companion object {
        private const val TAG = "AutomotiveRepository"

        // Tope de cada petición de Android Auto: sin él, con el servidor caído cada pantalla espera
        // la conexión y la lectura completas (20 s + 30 s) antes de mostrar el error.
        private const val CALL_TIMEOUT_SECONDS = 15L

        // Canciones para "Ok Google, pon …".
        private const val VOICE_SEARCH_SONGS = 50

        // Clave de Android Auto para el estilo de un solo elemento (lista o cuadrícula).
        private const val CONTENT_STYLE_SINGLE_ITEM = "android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT"

        // Las respuestas de Retrofit llegan al hilo principal y mapear canciones consulta las
        // descargas de cada una: el mapeo y las lecturas de la base de datos se hacen aquí.
        private val MAPPING_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor()

        // Un solo hilo para la tabla de la sesión: el borrado al arrancar va antes que las
        // inserciones, y cada lectura ve lo insertado antes que ella.
        private val SESSION_DB_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor()

        private val BROWSE_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor()

        // Marca de cada lista en la tabla de la sesión. Siempre creciente, para que dos listas
        // guardadas en el mismo milisegundo no se mezclen.
        private val lastTimestamp = AtomicLong()

        private fun nextTimestamp(): Long =
            lastTimestamp.updateAndGet { previous -> maxOf(previous + 1, System.currentTimeMillis()) }

        // Las peticiones de Android Auto, con su tope de tiempo.
        private fun withTimeout(call: Call<ApiResponse>): Call<ApiResponse> {
            // timeout() construye la petición en el acto: sin sesión Retrofit lanza aquí, en el hilo
            // de Media3, y se caería la app. Así el fallo llega por onFailure al encolar.
            try {
                call.timeout().timeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Sin tope de tiempo para la petición")
            }
            return call
        }

        // Respuesta válida o null (error HTTP, cuerpo vacío o status "failed"). Una respuesta
        // válida sin la lista es una lista vacía: Subsonic omite las listas sin elementos.
        private fun okResponseOrNull(response: Response<ApiResponse>): SubsonicResponse? {
            if (!response.isSuccessful) return null
            val subsonicResponse = try {
                response.body()?.subsonicResponse
            } catch (e: RuntimeException) {
                null
            }
            if (subsonicResponse == null || ResponseStatus.FAILED == subsonicResponse.status) return null
            return subsonicResponse
        }

        // Petición síncrona (solo fuera del hilo principal): respuesta válida o null.
        private fun fetch(call: Call<ApiResponse>): SubsonicResponse? = try {
            okResponseOrNull(withTimeout(call).execute())
        } catch (e: Exception) {
            Log.w(TAG, "Petición fallida")
            null
        }

        private fun albumList(type: String, size: Int): List<AlbumID3>? {
            val response = fetch(App.getSubsonicClientInstance(false).albumSongListClient.getAlbumList2(type, size, 0, null, null))
                ?: return null
            return response.albumList2?.albums.orEmpty()
        }

        private fun <T> firstItems(list: List<T>, max: Int): List<T> = ArrayList(list.subList(0, minOf(max, list.size)))

        private fun itemsResult(mediaItems: List<MediaItem>): BrowseItems = LibraryResult.ofItemList(ImmutableList.copyOf(mediaItems), null)

        private fun getString(resId: Int): String = App.getContext().getString(resId)

        private fun iconUri(resId: Int): Uri = Uri.parse("android.resource://" + BuildConfig.APPLICATION_ID + "/" + resId)

        private fun coverOrIcon(coverArtId: String?, iconRes: Int): Uri =
            if (!coverArtId.isNullOrEmpty()) AlbumArtContentProvider.contentUri(coverArtId) else iconUri(iconRes)

        // Rejilla para lo que hay dentro (álbumes y artistas).
        private fun gridStyleExtras(): Bundle = Bundle().apply {
            putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
            putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
        }

        // Una canción que no se puede mapear no impide mostrar el resto.
        private fun mapSongs(songs: List<Child>, parentId: String?): MutableList<MediaItem> {
            val mediaItems = ArrayList<MediaItem>(songs.size)
            for (song in songs) {
                try {
                    mediaItems.add(if (parentId != null) MappingUtil.mapMediaItem(song, parentId) else MappingUtil.mapMediaItem(song))
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Canción omitida")
                }
            }
            return mediaItems
        }

        private fun extrasOf(item: MediaItem): Bundle = item.mediaMetadata.extras?.let { Bundle(it) } ?: Bundle()

        private fun withExtras(item: MediaItem, extras: Bundle): MediaItem =
            item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build()).build()

        /** Pone el elemento bajo un título de grupo (los del mismo título deben ir seguidos). */
        @JvmStatic
        fun withGroup(item: MediaItem, title: String?): MediaItem {
            val extras = extrasOf(item)
            extras.putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, title)
            return withExtras(item, extras)
        }

        private fun asListRow(item: MediaItem): MediaItem {
            val extras = extrasOf(item)
            extras.putInt(CONTENT_STYLE_SINGLE_ITEM, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
            return withExtras(item, extras)
        }

        private fun sortKey(album: AlbumID3): String = album.sortName?.takeIf { it.isNotEmpty() } ?: album.name ?: ""

        // Merge the server's internet radios with the user's locally-added ones, sorted by name
        // (case-insensitive, null names first). Pulled out so that locals are always included even
        // when the server returns none is covered by a unit test.
        @JvmStatic
        @VisibleForTesting
        fun mergeAndSortRadioStations(
            serverStations: List<InternetRadioStation>?,
            localStations: List<InternetRadioStation>?,
        ): List<InternetRadioStation> =
            (serverStations.orEmpty() + localStations.orEmpty()).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name ?: "" })

        @JvmStatic
        @VisibleForTesting
        fun setMultiDiscTitleGrouping(context: Context, discTitles: List<DiscTitle>?, mediaItems: MutableList<MediaItem>) {
            val discTitleMap = getMultiDiscTitles(context, discTitles, mediaItems)
            if (discTitleMap.isEmpty()) return
            for (i in mediaItems.indices) {
                val mediaItem = mediaItems[i]
                val disc = mediaItem.mediaMetadata.discNumber ?: continue
                val extras = extrasOf(mediaItem)
                extras.putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, discTitleMap[disc])
                mediaItems[i] = withExtras(mediaItem, extras)
            }
        }

        @JvmStatic
        @VisibleForTesting
        fun getMultiDiscTitles(context: Context, discTitles: List<DiscTitle>?, mediaItems: List<MediaItem>): Map<Int, String> {
            val discs = mediaItems.mapNotNull { it.mediaMetadata.discNumber }.distinct()
            if (discs.size < 2) return emptyMap()

            val discTitleMap = HashMap<Int, String>()
            for (discTitle in discTitles.orEmpty()) {
                val disc = discTitle.disc
                val title = discTitle.title
                if (disc == null || title.isNullOrBlank()) continue
                discTitleMap[disc] = context.getString(R.string.disc_titlefull, disc.toString(), title)
            }
            for (disc in discs) {
                discTitleMap.getOrPut(disc) { context.getString(R.string.disc_titleless, disc.toString()) }
            }
            return discTitleMap
        }

        // Un álbum por artista, de los más escuchados y luego de los recientes, sin recopilatorios
        // (mismo criterio que el inicio del móvil).
        @JvmStatic
        @VisibleForTesting
        fun artistMixSources(frequent: List<AlbumID3>?, recent: List<AlbumID3>?): List<AlbumID3> {
            val picked = ArrayList<AlbumID3>()
            val seen = HashSet<String>()
            for (source in listOf(frequent, recent)) {
                for (album in source.orEmpty()) {
                    if (picked.size >= ConstantsAA.HOME_ARTIST_MIXES) return picked
                    val artistId = album.artistId
                    if (artistId.isNullOrEmpty()) continue
                    if (album.isCompilation == true || SimilarRadio.isVariousArtists(album.artist)) continue
                    if (seen.add(artistId)) picked.add(album)
                }
            }
            return picked
        }

        /** Letra de grupo de un nombre: primera letra sin tilde, en mayúscula; si no es letra, "#". */
        @JvmStatic
        @VisibleForTesting
        fun groupLetter(name: String?): String {
            if (name.isNullOrEmpty()) return "#"
            val first = Normalizer.normalize(name.substring(0, 1), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
            if (first.isEmpty() || !Character.isLetter(first[0])) return "#"
            return first.uppercase(Locale.ROOT)
        }

        private fun <T> querySession(query: Callable<T>): T? = try {
            SESSION_DB_EXECUTOR.submit(query).get()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (e: ExecutionException) {
            Log.w(TAG, "Consulta de la sesión fallida")
            null
        }
    }
}
