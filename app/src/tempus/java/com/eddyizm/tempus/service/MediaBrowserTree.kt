package com.eddyizm.tempus.service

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
import com.eddyizm.tempus.BuildConfig
import com.eddyizm.tempus.repository.AutomotiveRepository
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.eddyizm.tempus.R
import com.eddyizm.tempus.util.ConstantsAA
import androidx.core.net.toUri
import androidx.media3.session.SessionError
import com.eddyizm.tempus.util.Preferences.getServerId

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

    // Cuatro pestañas fijas (Inicio, Recientes, Álbumes, Artistas); el resto de secciones va en Inicio.
    fun buildTree() {
        // clear before rebuild
        treeNodes.clear()

        // Root level
        treeNodes[ConstantsAA.ROOT_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = true,
                    title = "Root Folder",
                    mediaId = ConstantsAA.ROOT_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                )
            )

        treeNodes[ConstantsAA.HOME_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = false,
                    title = appContext.getString(R.string.aa_home),
                    mediaId = ConstantsAA.HOME_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_home),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                )
            )

        treeNodes[ConstantsAA.LAST_PLAYED_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = true,
                    title = appContext.getString(R.string.aa_recent_albums),
                    mediaId = ConstantsAA.LAST_PLAYED_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_recent),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS
                )
            )
			
        treeNodes[ConstantsAA.ALBUMS_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = true,
                    title = appContext.getString(R.string.aa_albums),
                    mediaId = ConstantsAA.ALBUMS_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_albums),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS
                )
            )
			
        treeNodes[ConstantsAA.ARTISTS_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = true,
                    title = appContext.getString(R.string.aa_artists),
                    mediaId = ConstantsAA.ARTISTS_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_artists),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS
                )
            )
			
        treeNodes[ConstantsAA.PLAYLIST_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = false,
                    title = appContext.getString(R.string.aa_playlists),
                    mediaId = ConstantsAA.PLAYLIST_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_playlist),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
                )
            )

        treeNodes[ConstantsAA.RADIO_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = false,
                    title = appContext.getString(R.string.aa_radio),
                    mediaId = ConstantsAA.RADIO_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_radio),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS
                )
            )

        treeNodes[ConstantsAA.MOST_PLAYED_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = true,
                    title = appContext.getString(R.string.aa_album_most_played),
                    mediaId = ConstantsAA.MOST_PLAYED_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_mostplayed),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS
                )
            )
        treeNodes[ConstantsAA.RECENTLY_ADDED_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = true,
                    title = appContext.getString(R.string.aa_album_recently_added),
                    mediaId = ConstantsAA.RECENTLY_ADDED_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_added_album),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS
                )
            )
		
        treeNodes[ConstantsAA.RECENT_TRACKS_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = false,
                    title = appContext.getString(R.string.aa_song_recently_played),
                    mediaId = ConstantsAA.RECENT_TRACKS_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_recent_title),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                )
            )

        treeNodes[ConstantsAA.STARRED_TRACKS_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = false,
                    title = appContext.getString(R.string.aa_starred_tracks),
                    mediaId = ConstantsAA.STARRED_TRACKS_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_star_title),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                )
            )

        treeNodes[ConstantsAA.STARRED_ALBUMS_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = true,
                    title = appContext.getString(R.string.aa_starred_albums),
                    mediaId = ConstantsAA.STARRED_ALBUMS_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_star_album),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS
                )
            )

        treeNodes[ConstantsAA.STARRED_ARTISTS_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = true,
                    title = appContext.getString(R.string.aa_starred_artists),
                    mediaId = ConstantsAA.STARRED_ARTISTS_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_artists),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS
                )
            )

        treeNodes[ConstantsAA.RANDOM_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = false,
                    title = appContext.getString(R.string.aa_random),
                    mediaId = ConstantsAA.RANDOM_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_random),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                )
            )

        treeNodes[ConstantsAA.GENRES_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = false,
                    title = appContext.getString(R.string.aa_genres),
                    mediaId = ConstantsAA.GENRES_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_genres),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                )
            )

        treeNodes[ConstantsAA.DOWNLOADED_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = false,
                    title = appContext.getString(R.string.download_title_section),
                    mediaId = ConstantsAA.DOWNLOADED_ID,
                    isPlayable = false,
                    isBrowsable = true,
                    imageUri = iconUri(R.drawable.ic_aa_downloaded),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                )
            )

        treeNodes[ConstantsAA.QUICKMIX_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = false,
                    title = appContext.getString(R.string.aa_quick_mix),
                    artist = "Nav4Android",
                    mediaId = ConstantsAA.MADE_FOR_YOU_SOURCE
                            + "[" +ConstantsAA.NUMBER_OF_TRACKS_IN_SMALL_MIX + "]"
                            + ConstantsAA.QUICKMIX_ID,
                    isPlayable = true,
                    isBrowsable = false,
                    imageUri = iconUri(R.drawable.ic_aa_quickmix),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                )
            )

        treeNodes[ConstantsAA.MYMIX_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = false,
                    title = appContext.getString(R.string.aa_my_mix),
                    artist = "Nav4Android",
                    mediaId = ConstantsAA.MADE_FOR_YOU_SOURCE
                            + "[" + ConstantsAA.NUMBER_OF_TRACKS_IN_MEDIUM_MIX + "]"
                            + ConstantsAA.MYMIX_ID,
                    isPlayable = true,
                    isBrowsable = false,
                    imageUri = iconUri(R.drawable.ic_aa_mymix),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                )
            )

        treeNodes[ConstantsAA.DISCOVERYMIX_ID] =
            MediaItemNode(
                buildMediaItem(
                    gridView = false,
                    title = appContext.getString(R.string.aa_discovery_mix),
                    artist = "Nav4Android",
                    mediaId = ConstantsAA.MADE_FOR_YOU_SOURCE
                            + "[" + ConstantsAA.NUMBER_OF_TRACKS_IN_LARGE_MIX + "]"
                            + ConstantsAA.DISCOVERYMIX_ID,
                    isPlayable = true,
                    isBrowsable = false,
                    imageUri = iconUri(R.drawable.ic_aa_discoverymix),
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                )
            )

        val root = treeNodes[ConstantsAA.ROOT_ID]!!
        listOf(
            ConstantsAA.HOME_ID,
            ConstantsAA.LAST_PLAYED_ID,
            ConstantsAA.ALBUMS_ID,
            ConstantsAA.ARTISTS_ID
        ).forEach { root.addChild(it) }

        // Descargas primero: es la única sección que funciona sin conexión.
        val home = treeNodes[ConstantsAA.HOME_ID]!!
        listOf(
            ConstantsAA.DOWNLOADED_ID,
            ConstantsAA.PLAYLIST_ID,
            ConstantsAA.RADIO_ID,
            ConstantsAA.MOST_PLAYED_ID,
            ConstantsAA.RECENTLY_ADDED_ID,
            ConstantsAA.QUICKMIX_ID,
            ConstantsAA.MYMIX_ID,
            ConstantsAA.DISCOVERYMIX_ID,
            ConstantsAA.STARRED_ARTISTS_ID,
            ConstantsAA.STARRED_ALBUMS_ID,
            ConstantsAA.STARRED_TRACKS_ID,
            ConstantsAA.RANDOM_ID,
            ConstantsAA.RECENT_TRACKS_ID,
            ConstantsAA.GENRES_ID
        ).forEach { home.addChild(it) }
    }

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
        return when (id) {
            ConstantsAA.ROOT_ID -> nodeChildren(ConstantsAA.ROOT_ID)

            ConstantsAA.HOME_ID -> nodeChildren(ConstantsAA.HOME_ID)

            ConstantsAA.LAST_PLAYED_ID -> automotiveRepository.getAlbums(
                ConstantsAA.ALBUM_ID,
                "recent",
                ConstantsAA.NUMBER_OF_DISPLAYED_ALBUMS,
                false)
            ConstantsAA.ALBUMS_ID -> automotiveRepository.getAlbums(
                ConstantsAA.ALBUM_ID,
                "alphabeticalByName",
                ConstantsAA.MAX_ITEMS,
                true)
            ConstantsAA.ARTISTS_ID -> automotiveRepository.getArtists(
                ConstantsAA.ARTIST_ID,
                true)
            ConstantsAA.PLAYLIST_ID -> automotiveRepository.getPlaylists(ConstantsAA.PLAYLIST_ID)
            ConstantsAA.RADIO_ID -> automotiveRepository.getInternetRadioStations()
            ConstantsAA.MOST_PLAYED_ID -> automotiveRepository.getAlbums(
                ConstantsAA.ALBUM_ID,
                "frequent",
                ConstantsAA.NUMBER_OF_DISPLAYED_ALBUMS,
                false)
            ConstantsAA.RECENT_TRACKS_ID -> automotiveRepository.getRecentlyPlayedSongs(
                getServerId(),
                ConstantsAA.NUMBER_OF_DISPLAYED_RECENT_TRACKS)
            ConstantsAA.RECENTLY_ADDED_ID -> automotiveRepository.getAlbums(
                ConstantsAA.ALBUM_ID,
                "newest",
                ConstantsAA.NUMBER_OF_DISPLAYED_ALBUMS,
                false)
            ConstantsAA.DOWNLOADED_ID -> automotiveRepository.getDownloadedSongs()
            ConstantsAA.STARRED_TRACKS_ID -> automotiveRepository.getStarredSongs()
            ConstantsAA.STARRED_ALBUMS_ID -> automotiveRepository.getStarredAlbums(
                ConstantsAA.ALBUM_ID,
                true)
            ConstantsAA.STARRED_ARTISTS_ID -> automotiveRepository.getStarredArtists(
                ConstantsAA.ARTIST_ID,
                true)
            ConstantsAA.RANDOM_ID -> automotiveRepository.getRandomSongs(ConstantsAA.MAX_SHUFFLE_ITEMS)
            ConstantsAA.GENRES_ID -> automotiveRepository.getGenres(ConstantsAA.GENRES_ID)

            ConstantsAA.JUMP_TO_ALBUMS_ID -> automotiveRepository.getAlbums(
                ConstantsAA.ALBUM_ID,
                "alphabeticalByName",
                ConstantsAA.MAX_ITEMS,
                false)
            ConstantsAA.JUMP_TO_STARRED_ALBUMS_ID -> automotiveRepository.getStarredAlbums(
                ConstantsAA.ALBUM_ID,
                false)
            ConstantsAA.JUMP_TO_ARTISTS_ID -> automotiveRepository.getArtists(
                ConstantsAA.ARTIST_ID,
                false)
            ConstantsAA.JUMP_TO_STARRED_ARTISTS_ID -> automotiveRepository.getStarredArtists(
                ConstantsAA.ARTIST_ID,
                false)
            ConstantsAA.ARTISTS_BY_ALBUMS_ID -> automotiveRepository.getAlbums(
                ConstantsAA.ALBUM_ID,
                "alphabeticalByArtist",
                ConstantsAA.MAX_ITEMS,
                false)

            else -> {
                if (id.startsWith(ConstantsAA.GENRES_ID)) {
                    return automotiveRepository.getSongsByGenre(id.removePrefix(ConstantsAA.GENRES_ID), ConstantsAA.MAX_ITEMS)
                }

                if (id.startsWith(ConstantsAA.PLAYLIST_ID)) {
                    return automotiveRepository.getPlaylistSongs(id.removePrefix(ConstantsAA.PLAYLIST_ID))
                }

                if (id.startsWith(ConstantsAA.ALBUM_ID)) {
                    return automotiveRepository.getAlbumTracks(id.removePrefix(ConstantsAA.ALBUM_ID))
                }

                if (id.startsWith(ConstantsAA.ARTIST_ID)) {
                    return automotiveRepository.getArtistAlbum(ConstantsAA.ALBUM_ID,id.removePrefix(ConstantsAA.ARTIST_ID))
                }

                return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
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
