package io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog

import android.os.Bundle
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaylistChooserDialog
import io.github.jimenezgarciaca.nav4android.ui.sheet.OptionsSheetDialog
import io.github.jimenezgarciaca.nav4android.ui.sheet.SheetAction
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioReader
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences

/** Hoja de un grupo de descargas (álbum, artista o lista) (R3). */
@UnstableApi
class DownloadedBottomSheetDialog : OptionsSheetDialog() {
    private lateinit var songs: List<Child>

    override fun setup(args: Bundle): Boolean {
        songs = args.getParcelableArrayList<Child>(Constants.DOWNLOAD_GROUP)?.takeIf { it.isNotEmpty() } ?: return false
        state.title = args.getString(Constants.DOWNLOAD_GROUP_TITLE).orEmpty()
        state.subtitle = args.getString(Constants.DOWNLOAD_GROUP_SUBTITLE).orEmpty()
        state.coverArtId = songs.first().coverArtId
        state.quick = listOf(
            SheetAction(R.drawable.ic_skip_next, R.string.sheet_quick_next) { enqueue(true) },
            SheetAction(R.drawable.ic_queue, R.string.sheet_quick_queue) { enqueue(false) },
            SheetAction(R.drawable.ic_playlist_add, R.string.sheet_quick_playlist, ::addToPlaylist),
        )
        val rows = mutableListOf<SheetAction>()
        if (songs.size > 1) rows += SheetAction(R.drawable.ic_shuffle, R.string.downloaded_bottom_sheet_shuffle, ::shuffle)
        rows += SheetAction(R.drawable.ic_delete,
            if (songs.size > 1) R.string.downloaded_bottom_sheet_remove_all else R.string.downloaded_bottom_sheet_remove, ::remove)
        state.rows = rows
        return true
    }

    private fun enqueue(next: Boolean) {
        MediaManager.enqueue(main.mediaBrowserListenableFuture, songs, next)
        main.setBottomSheetInPeek(true)
    }

    private fun shuffle() {
        MediaManager.startQueue(main.mediaBrowserListenableFuture, songs.shuffled(), 0, state.title)
        main.setBottomSheetInPeek(true)
    }

    private fun addToPlaylist() {
        PlaylistChooserDialog().apply { arguments = Bundle().apply { putParcelableArrayList(Constants.TRACKS_OBJECT, ArrayList(songs)) } }
            .show(main.supportFragmentManager, null)
    }

    private fun remove() {
        if (Preferences.getDownloadDirectoryUri() == null) {
            DownloadUtil.getDownloadTracker(main).remove(MappingUtil.mapDownloads(songs), songs.map { Download(it) })
        } else {
            songs.forEach { ExternalAudioReader.delete(it) }
        }
    }
}
