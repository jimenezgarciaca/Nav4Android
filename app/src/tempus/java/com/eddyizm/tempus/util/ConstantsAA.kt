package com.eddyizm.tempus.util

object ConstantsAA {
    // Android Auto max items
    const val MAX_ITEMS = 500
    const val MAX_SHUFFLE_ITEMS = 100

    // Android Auto displayed constants
    const val NUMBER_OF_DISPLAYED_ALBUMS = 15
    const val NUMBER_OF_DISPLAYED_RECENT_TRACKS = 100

    // Android Root function
    const val ROOT_ID = "[rootID]"
    // Android Auto functions
    const val HOME_ID = "[homeID]"
    const val LAST_PLAYED_ID = "[lastPlayedID]"
    const val ALBUMS_ID = "[albumsID]"
    const val ARTISTS_ID = "[artistsID]"
    const val MOST_PLAYED_ID = "[mostPlayedID]"
    const val PLAYLIST_ID = "[playlistID]"
    const val RADIO_ID = "[radioID]"
    const val RECENTLY_ADDED_ID = "[recentlyAddedID]"
    const val STARRED_TRACKS_ID = "[starredTracksID]"
    const val STARRED_ALBUMS_ID = "[starredAlbumsID]"
    const val STARRED_ARTISTS_ID = "[starredArtistsID]"
    const val RANDOM_ID = "[randomID]"
    const val GENRES_ID = "[genresID]"
    const val RECENT_TRACKS_ID = "[recentTracksID]"
    const val DOWNLOADED_ID = "[downloadedID]"

    // Android Auto System functions
    const val ALBUM_ID = "[albumID]"
    const val ARTIST_ID = "[artistID]"
    const val JUMP_TO_ALBUMS_ID = "[jumpToAlbumsID]"
    const val JUMP_TO_STARRED_ALBUMS_ID = "[jumpToStarredAlbumsID]"
    const val JUMP_TO_ARTISTS_ID = "[jumpToArtistsID]"
    const val JUMP_TO_STARRED_ARTISTS_ID = "[jumpToStarredArtistsID]"
    const val ARTISTS_BY_ALBUMS_ID = "[artistsByAlbumsID]"
    const val QUICKMIX_ID = "[quickmixID]"
    const val MYMIX_ID = "[mymixID]"
    const val DISCOVERYMIX_ID = "[discoverymixID]"

    // Pestañas y entradas de Biblioteca
    const val LIBRARY_ID = "[libraryID]"
    const val LIBRARY_ALBUMS_ID = "[libraryAlbumsID]"
    const val LIBRARY_ARTISTS_ID = "[libraryArtistsID]"

    // Elementos que suenan al tocarlos: prefijo + id. Los resuelve MediaLibrarySessionCallback.
    const val PLAY_ALBUM = "[playAlbum]"
    const val SHUFFLE_ALBUM = "[shuffleAlbum]"
    const val PLAY_PLAYLIST = "[playPlaylist]"
    const val SHUFFLE_PLAYLIST = "[shufflePlaylist]"
    const val SHUFFLE_ARTIST = "[shuffleArtist]"
    const val SHUFFLE_GENRE = "[shuffleGenre]"
    const val SHUFFLE_STARRED = "[shuffleStarred]"
    const val SHUFFLE_DOWNLOADS = "[shuffleDownloads]"
    const val MIX_DISCOVERY = "[mixDiscovery]"

    // Inicio
    const val HOME_ALBUMS_PER_SECTION = 6
    const val HOME_ARTIST_MIXES = 4
    const val DISCOVERY_SIZE = 50
    const val ARTIST_SHUFFLE_MAX_ALBUMS = 20

    // Android Auto Source tag
    const val QUEUE_CACHED_SOURCE = "[aaQueueCachedSource]"
    const val INSTANTMIX_SOURCE = "[instantMixSource]"
    const val MADE_FOR_YOU_SOURCE = "[madeForYouSource]"

    // Android Auto mix sizes
    const val NUMBER_OF_TRACKS_IN_SMALL_MIX = 12
    const val NUMBER_OF_TRACKS_IN_MEDIUM_MIX = 15
    const val NUMBER_OF_TRACKS_IN_LARGE_MIX = 18

    // Android Auto MadeForYou constants
    const val NUMBER_OF_RECENT_ALBUMS_FOR_MIX = 20
    const val NUMBER_OF_RECENT_TRACKS_FOR_MIX = 50
}