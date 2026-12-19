package io.github.jimenezgarciaca.nav4android.ui

import android.widget.Toast
import androidx.media3.session.MediaBrowser
import com.google.common.util.concurrent.ListenableFuture
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.AlbumRepository
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity

/** Lo que hacen los botones de reproducir de casillas y carátulas (R3). */
object PlaybackShortcuts {
    /** El álbum entero desde la primera pista, con su nombre como origen de la cola. */
    @JvmStatic
    fun playAlbum(activity: MainActivity, browser: ListenableFuture<MediaBrowser>?, album: AlbumID3) {
        val title = album.name
        AlbumRepository().getAlbumTracks(album.id) { songs ->
            if (activity.isFinishing || activity.isDestroyed) return@getAlbumTracks
            if (songs.isEmpty()) {
                Toast.makeText(activity, R.string.home_mix_empty, Toast.LENGTH_SHORT).show()
                return@getAlbumTracks
            }
            MediaManager.startQueue(browser, songs, 0, title)
            activity.setBottomSheetInPeek(true)
        }
    }
}
