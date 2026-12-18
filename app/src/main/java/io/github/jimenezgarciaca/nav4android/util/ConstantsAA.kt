package io.github.jimenezgarciaca.nav4android.util

object ConstantsAA {
    // Android Auto max items
    const val MAX_ITEMS = 500
    const val MAX_SHUFFLE_ITEMS = 100

    // Android Auto displayed constants
    const val NUMBER_OF_DISPLAYED_ALBUMS = 15

    // Android Root function
    const val ROOT_ID = "[rootID]"
    // Android Auto functions
    const val HOME_ID = "[homeID]"
    const val PLAYLIST_ID = "[playlistID]"
    const val RADIO_ID = "[radioID]"
    const val STARRED_TRACKS_ID = "[starredTracksID]"
    const val GENRES_ID = "[genresID]"
    const val DOWNLOADED_ID = "[downloadedID]"

    // Android Auto System functions
    const val ALBUM_ID = "[albumID]"
    const val ARTIST_ID = "[artistID]"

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

}