package io.github.jimenezgarciaca.nav4android.ui.fragment.bottomsheetdialog

import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository
import io.github.jimenezgarciaca.nav4android.repository.SimilarRadio
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaylistChooserDialog
import io.github.jimenezgarciaca.nav4android.ui.sheet.OptionsSheetDialog
import io.github.jimenezgarciaca.nav4android.ui.sheet.SheetAction
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.viewmodel.ArtistBottomSheetViewModel

/** Hoja de un artista (R3). Las opciones con todas sus canciones las cargan al tocarlas. */
@UnstableApi
class ArtistBottomSheetDialog : OptionsSheetDialog() {
    private lateinit var artist: ArtistID3
    private lateinit var viewModel: ArtistBottomSheetViewModel

    override fun setup(args: Bundle): Boolean {
        artist = args.getParcelable<ArtistID3>(Constants.ARTIST_OBJECT)?.strippedForNav() ?: return false
        viewModel = ViewModelProvider(requireActivity())[ArtistBottomSheetViewModel::class.java]
        viewModel.setArtist(artist)
        state.title = artist.name.orEmpty()
        state.coverArtId = artist.coverArtId
        state.placeholder = R.drawable.ic_placeholder_artist
        state.circleCover = true
        state.favorite = FavoriteRegistry.resolve(FavoriteRegistry.Kind.ARTIST, artist.id, artist.starred != null)
        state.onFavorite = { viewModel.setFavorite() }
        state.quick = listOf(
            SheetAction(R.drawable.ic_skip_next, R.string.sheet_quick_next) { withAllTracks { MediaManager.enqueue(main.mediaBrowserListenableFuture, it, true); main.setBottomSheetInPeek(true) } },
            SheetAction(R.drawable.ic_queue, R.string.sheet_quick_queue) { withAllTracks { MediaManager.enqueue(main.mediaBrowserListenableFuture, it, false); main.setBottomSheetInPeek(true) } },
            SheetAction(R.drawable.ic_playlist_add, R.string.sheet_quick_playlist) { withAllTracks(::addToPlaylist) },
        )
        state.rows = listOf(
            SheetAction(R.drawable.ic_radio, R.string.radio_artist, ::radio),
            SheetAction(R.drawable.ic_shuffle, R.string.artist_bottom_sheet_shuffle, ::shuffle),
        )
        return true
    }

    private fun withAllTracks(action: (List<Child>) -> Unit) {
        val activity = main
        Toast.makeText(activity, R.string.artist_bottom_sheet_loading_tracks, Toast.LENGTH_SHORT).show()
        val live = viewModel.artistAllTracks
        live.observe(activity) { songs ->
            live.removeObservers(activity)
            val playable = ArrayList(songs.orEmpty())
            MusicUtil.ratingFilter(playable)
            if (playable.isNotEmpty()) action(playable)
        }
    }

    private fun radio() {
        Toast.makeText(main, R.string.radio_preparing, Toast.LENGTH_SHORT).show()
        MediaManager.startSimilarRadio(main.mediaBrowserListenableFuture,
            SimilarRadio.Seed.of(Constants.SeedType.ARTIST, artist.id, artist.id, artist.name), null, null)
        main.setBottomSheetInPeek(true)
    }

    private fun shuffle() {
        val activity = main
        val live = ArtistRepository().getRandomSong(artist, 50)
        live.observe(activity) { songs ->
            live.removeObservers(activity)
            val playable = ArrayList(songs.orEmpty())
            MusicUtil.ratingFilter(playable)
            if (playable.isNotEmpty()) {
                MediaManager.startQueue(activity.mediaBrowserListenableFuture, playable, 0, artist.name)
                activity.setBottomSheetInPeek(true)
            }
        }
    }

    private fun addToPlaylist(songs: List<Child>) {
        PlaylistChooserDialog().apply { arguments = Bundle().apply { putParcelableArrayList(Constants.TRACKS_OBJECT, ArrayList(songs)) } }
            .show(main.supportFragmentManager, null)
    }
}
