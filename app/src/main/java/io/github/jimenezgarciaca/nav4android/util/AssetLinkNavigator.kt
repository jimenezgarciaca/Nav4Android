package io.github.jimenezgarciaca.nav4android.util

import android.os.Bundle
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.AlbumRepository
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.repository.SongRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Genre
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.viewmodel.SongBottomSheetViewModel

/** Abre el destino de un enlace interno (canción, álbum, artista, lista, género o año). */
@UnstableApi
class AssetLinkNavigator(private val activity: MainActivity) {
    private val songRepository = SongRepository()
    private val albumRepository = AlbumRepository()
    private val artistRepository = ArtistRepository()
    private val playlistRepository = PlaylistRepository()

    fun open(assetLink: AssetLinkUtil.AssetLink?) {
        assetLink ?: return
        val id = assetLink.id
        when (assetLink.type) {
            AssetLinkUtil.TYPE_SONG -> once(songRepository.getSong(id), R.string.asset_link_error_song) { child ->
                ViewModelProvider(activity)[SongBottomSheetViewModel::class.java].song = child
                activity.navController.navigate(R.id.songBottomSheetDialog, Bundle().apply { putParcelable(Constants.TRACK_OBJECT, child) })
            }
            AssetLinkUtil.TYPE_ALBUM -> once(albumRepository.getAlbum(id), R.string.asset_link_error_album) { album ->
                go(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album.strippedForNav()) })
            }
            AssetLinkUtil.TYPE_ARTIST -> once(artistRepository.getArtist(id), R.string.asset_link_error_artist) { artist ->
                go(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist.strippedForNav()) })
            }
            AssetLinkUtil.TYPE_PLAYLIST -> once(playlistRepository.getPlaylist(id), R.string.asset_link_error_playlist) { playlist ->
                go(R.id.playlistPageFragment, Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, playlist) })
            }
            AssetLinkUtil.TYPE_GENRE -> {
                val name = id.trim()
                if (name.isEmpty()) return toast(R.string.asset_link_error_unsupported)
                val genre = Genre().apply { genre = name; songCount = 0; albumCount = 0 }
                go(R.id.albumListPageFragment, Bundle().apply {
                    putParcelable(Constants.GENRE_OBJECT, genre)
                    putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE)
                    putString(Constants.ALBUM_BY_GENRE, Constants.ALBUM_BY_GENRE)
                })
            }
            AssetLinkUtil.TYPE_YEAR -> {
                val year = id.trim().toIntOrNull() ?: return toast(R.string.asset_link_error_unsupported)
                go(R.id.songListPageFragment, Bundle().apply {
                    putInt("year_object", year)
                    putString(Constants.MEDIA_BY_YEAR, Constants.MEDIA_BY_YEAR)
                })
            }
            else -> toast(R.string.asset_link_error_unsupported)
        }
    }

    private fun <T> once(live: LiveData<T>, @StringRes error: Int, action: (T & Any) -> Unit) {
        live.observe(activity, object : Observer<T> {
            override fun onChanged(value: T) {
                live.removeObserver(this)
                if (value == null) toast(error) else action(value)
            }
        })
    }

    private fun go(destination: Int, args: Bundle) = activity.runOnUiThread { activity.navController.navigate(destination, args) }

    private fun toast(@StringRes text: Int) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
}
