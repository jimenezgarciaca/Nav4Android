package io.github.jimenezgarciaca.nav4android.service

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaItem.SubtitleConfiguration
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import io.github.jimenezgarciaca.nav4android.BuildConfig
import io.github.jimenezgarciaca.nav4android.repository.AutomotiveRepository
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.util.ConstantsAA
import androidx.core.net.toUri
import androidx.media3.session.SessionError

@UnstableApi
object MediaBrowserTree {
    private lateinit var appContext: Context
    private lateinit var automotiveRepository: AutomotiveRepository

    private var treeNodes: MutableMap<String, MediaItemNode> = mutableMapOf()

    private fun iconUri(resId: Int): Uri =
        "android.resource://${BuildConfig.APPLICATION_ID}/$resId".toUri()

    private class MediaItemNode(val item: MediaItem) {
        private val children: MutableList<MediaItem> = ArrayList()

        fun addChild(childID: String) {
            this.children.add(treeNodes[childID]!!.item)
        }

        fun getChildren(): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val listenableFuture = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            val libraryResult = LibraryResult.ofItemList(children, null)

            listenableFuture.set(libraryResult)

            return listenableFuture
        }
    }

    @OptIn(UnstableApi::class)
    private fun buildMediaItem(
        gridView: Boolean,
        title: String,
        mediaId: String,
        isPlayable: Boolean,
        isBrowsable: Boolean,
        mediaType: @MediaMetadata.MediaType Int,
        subtitleConfigurations: List<SubtitleConfiguration> = mutableListOf(),
        album: String? = null,
        artist: String? = null,
        genre: String? = null,
        sourceUri: Uri? = null,
        imageUri: Uri? = null
    ): MediaItem {
        val extras = Bundle()
        if( gridView ) {
                extras.apply {
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
        }
        else{
            extras.apply {
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                )
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                )
            }
        }

        val metadata = MediaMetadata.Builder()
            .setAlbumTitle(album)
            .setTitle(title)
            .setArtist(artist)
            .setGenre(genre)
            .setIsBrowsable(isBrowsable)
            .setIsPlayable(isPlayable)
            .setArtworkUri(imageUri)
            .setMediaType(mediaType)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setSubtitleConfigurations(subtitleConfigurations)
            .setMediaMetadata(metadata)
            .setUri(sourceUri)
            .build()
    }
    fun initialize(
        context: Context,
        automotiveRepository: AutomotiveRepository) {
        this.automotiveRepository = automotiveRepository
        appContext = context.applicationContext
    }

    // Tres pestañas: Inicio (todo suena con un toque), Biblioteca (cuadrícula de entradas que se
    // abren) y Descargas (lo único que funciona sin conexión).
    fun buildTree() {
        treeNodes.clear()

        treeNodes[ConstantsAA.ROOT_ID] = MediaItemNode(
            buildMediaItem(
                gridView = true,
                title = "Root Folder",
                mediaId = ConstantsAA.ROOT_ID,
                isPlayable = false,
                isBrowsable = true,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
            )
        )

        tab(ConstantsAA.HOME_ID, R.string.aa_home, R.drawable.ic_aa_home, gridView = true)
        tab(ConstantsAA.LIBRARY_ID, R.string.aa_library, R.drawable.ic_aa_library, gridView = true)
        tab(ConstantsAA.DOWNLOADED_ID, R.string.download_title_section, R.drawable.ic_aa_downloaded, gridView = false)

        // Entradas de Biblioteca: el estilo indica cómo se ve lo que hay dentro.
        entry(ConstantsAA.STARRED_TRACKS_ID, R.string.aa_starred_songs, R.drawable.ic_aa_lib_favorites, gridView = false)
        entry(ConstantsAA.PLAYLIST_ID, R.string.aa_lists, R.drawable.ic_aa_lib_playlists, gridView = false)
        entry(ConstantsAA.LIBRARY_ARTISTS_ID, R.string.aa_artists, R.drawable.ic_aa_lib_artists, gridView = false)
        entry(ConstantsAA.LIBRARY_ALBUMS_ID, R.string.aa_albums, R.drawable.ic_aa_lib_albums, gridView = true)
        entry(ConstantsAA.GENRES_ID, R.string.aa_genres, R.drawable.ic_aa_lib_genres, gridView = false)
        entry(ConstantsAA.RADIO_ID, R.string.aa_stations, R.drawable.ic_aa_lib_stations, gridView = false)

        val root = treeNodes[ConstantsAA.ROOT_ID]!!
        listOf(ConstantsAA.HOME_ID, ConstantsAA.LIBRARY_ID, ConstantsAA.DOWNLOADED_ID).forEach { root.addChild(it) }

        val library = treeNodes[ConstantsAA.LIBRARY_ID]!!
        listOf(
            ConstantsAA.STARRED_TRACKS_ID,
            ConstantsAA.PLAYLIST_ID,
            ConstantsAA.LIBRARY_ARTISTS_ID,
            ConstantsAA.LIBRARY_ALBUMS_ID,
            ConstantsAA.GENRES_ID,
            ConstantsAA.RADIO_ID
        ).forEach { library.addChild(it) }
    }

    private fun tab(id: String, title: Int, icon: Int, gridView: Boolean) {
        treeNodes[id] = MediaItemNode(
            buildMediaItem(
                gridView = gridView,
                title = appContext.getString(title),
                mediaId = id,
                isPlayable = false,
                isBrowsable = true,
                imageUri = iconUri(icon),
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
            )
        )
    }

    private fun entry(id: String, title: Int, icon: Int, gridView: Boolean) = tab(id, title, icon, gridView)

    fun getRootItem(): MediaItem {
        return treeNodes[ConstantsAA.ROOT_ID]!!.item
    }

    // El árbol se construye en onGetLibraryRoot; si Android Auto pide un nodo antes (o uno que no
    // existe) se construye aquí o se devuelve un error, en lugar de lanzar NullPointerException.
    private fun nodeChildren(id: String): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        if (treeNodes.isEmpty()) buildTree()
        return treeNodes[id]?.getChildren()
            ?: Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
    }

    fun getChildren(
        id: String
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        val repo = automotiveRepository
        return when (id) {
            ConstantsAA.ROOT_ID -> nodeChildren(ConstantsAA.ROOT_ID)
            ConstantsAA.LIBRARY_ID -> nodeChildren(ConstantsAA.LIBRARY_ID)
            ConstantsAA.HOME_ID -> repo.getHome()
            ConstantsAA.DOWNLOADED_ID -> repo.withActions(repo.getDownloadedSongs(), null, ConstantsAA.SHUFFLE_DOWNLOADS)
            ConstantsAA.STARRED_TRACKS_ID -> repo.withActions(repo.getStarredSongs(), null, ConstantsAA.SHUFFLE_STARRED)
            ConstantsAA.PLAYLIST_ID -> repo.getPlaylists(ConstantsAA.PLAYLIST_ID)
            ConstantsAA.LIBRARY_ARTISTS_ID -> repo.getArtistsGrouped(ConstantsAA.ARTIST_ID)
            ConstantsAA.LIBRARY_ALBUMS_ID -> repo.getAlbumsGrouped(ConstantsAA.ALBUM_ID)
            ConstantsAA.GENRES_ID -> repo.getGenres(ConstantsAA.SHUFFLE_GENRE)
            ConstantsAA.RADIO_ID -> repo.getInternetRadioStations()

            else -> when {
                id.startsWith(ConstantsAA.PLAYLIST_ID) -> {
                    val playlistId = id.removePrefix(ConstantsAA.PLAYLIST_ID)
                    repo.withActions(
                        repo.getPlaylistSongs(playlistId),
                        ConstantsAA.PLAY_PLAYLIST + playlistId,
                        ConstantsAA.SHUFFLE_PLAYLIST + playlistId
                    )
                }
                id.startsWith(ConstantsAA.ALBUM_ID) -> {
                    val albumId = id.removePrefix(ConstantsAA.ALBUM_ID)
                    repo.withActions(
                        repo.getAlbumTracks(albumId),
                        ConstantsAA.PLAY_ALBUM + albumId,
                        ConstantsAA.SHUFFLE_ALBUM + albumId
                    )
                }
                id.startsWith(ConstantsAA.ARTIST_ID) ->
                    repo.getArtistAlbum(ConstantsAA.ALBUM_ID, id.removePrefix(ConstantsAA.ARTIST_ID))
                // Nodos de versiones anteriores que Android Auto pudiera tener guardados.
                else -> Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
            }
        }
    }

    fun search(query: String): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        return automotiveRepository.search(
            query,
            ConstantsAA.ALBUM_ID,
            ConstantsAA.ARTIST_ID
        )
    }
}
