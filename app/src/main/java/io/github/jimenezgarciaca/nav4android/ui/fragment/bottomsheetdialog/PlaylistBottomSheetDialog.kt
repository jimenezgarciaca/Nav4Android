package io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog

import android.os.Bundle
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.subsonic.models.PlaylistWithSongs
import io.github.jimenezgarciaca.nav4android.ui.sheet.OptionsSheetDialog
import io.github.jimenezgarciaca.nav4android.ui.sheet.SheetAction
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.MusicUtil

/** Hoja de una lista con sus canciones ya cargadas (R3). */
@UnstableApi
class PlaylistBottomSheetDialog : OptionsSheetDialog() {
    private lateinit var playlist: PlaylistWithSongs

    override fun setup(args: Bundle): Boolean {
        playlist = args.getParcelable(Constants.PLAYLIST_OBJECT) ?: return false
        state.title = playlist.name.orEmpty()
        state.subtitle = getString(R.string.playlist_counted_tracks, playlist.songCount, MusicUtil.getReadableDurationString(playlist.duration, false))
        state.coverArtId = playlist.coverArtId
        state.placeholder = R.drawable.ic_placeholder_playlist
        state.quick = listOf(
            SheetAction(R.drawable.ic_skip_next, R.string.sheet_quick_next) { enqueue(true) },
            SheetAction(R.drawable.ic_queue, R.string.sheet_quick_queue) { enqueue(false) },
        )
        return true
    }

    private fun enqueue(next: Boolean) {
        MediaManager.enqueue(main.mediaBrowserListenableFuture, playlist.entries, next)
        main.setBottomSheetInPeek(true)
    }
}
