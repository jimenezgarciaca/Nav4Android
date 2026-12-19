package io.github.jimenezgarciaca.nav4android.interfaces

import android.os.Bundle
import androidx.annotation.Keep

@Keep
interface ClickCallback {
    fun onMediaClick(bundle: Bundle?) {}
    fun onMediaLongClick(bundle: Bundle?) {}
    fun onAlbumClick(bundle: Bundle?) {}
    fun onAlbumLongClick(bundle: Bundle?) {}
    fun onAlbumPlay(bundle: Bundle?) {}
    fun onArtistClick(bundle: Bundle?) {}
    fun onArtistLongClick(bundle: Bundle?) {}
    fun onGenreClick(bundle: Bundle?) {}
    fun onPlaylistClick(bundle: Bundle?) {}
    fun onPlaylistLongClick(bundle: Bundle?) {}
    fun onYearClick(bundle: Bundle?) {}
    fun onServerClick(bundle: Bundle?) {}
    fun onInternetRadioStationClick(bundle: Bundle?) {}
    fun onInternetRadioStationLongClick(bundle: Bundle?) {}
    fun onMusicFolderPlay(bundle: Bundle?) {}
    fun onDownloadGroupLongClick(bundle: Bundle?) {}
}
