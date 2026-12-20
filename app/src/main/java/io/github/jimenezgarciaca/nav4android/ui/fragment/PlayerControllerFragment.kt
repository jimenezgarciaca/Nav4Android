package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.navigation.fragment.NavHostFragment
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.service.MediaService
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.components.NowPlayingArtworkPager
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaybackSpeedDialog
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaylistChooserDialog
import io.github.jimenezgarciaca.nav4android.ui.dialog.RatingDialog
import io.github.jimenezgarciaca.nav4android.ui.dialog.SleepTimerDialog
import io.github.jimenezgarciaca.nav4android.ui.dialog.TrackInfoDialog
import io.github.jimenezgarciaca.nav4android.ui.player.PlayerActions
import io.github.jimenezgarciaca.nav4android.ui.player.PlayerScreen
import io.github.jimenezgarciaca.nav4android.ui.player.PlayerUiState
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioWriter
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.util.SleepTimerManager
import io.github.jimenezgarciaca.nav4android.viewmodel.PlayerBottomSheetViewModel
import kotlinx.coroutines.delay

/**
 * Reproductor desplegado en Compose (R3, propuesta A). Lo aloja PlayerBottomSheetFragment con la
 * etiqueta "PlayerControllerFragment" y le llama goToControllerPage y updateQueueButtonTint.
 */
@UnstableApi
class PlayerControllerFragment : Fragment(), PlayerActions {
    private val activity get() = requireActivity() as MainActivity
    private lateinit var viewModel: PlayerBottomSheetViewModel
    private var browserFuture: ListenableFuture<MediaBrowser>? = null
    private var browser: MediaBrowser? = null
    private var metadata: MediaMetadata = MediaMetadata.EMPTY

    private var ui by mutableStateOf(PlayerUiState())
    private var currentIndex by mutableStateOf(0)
    private var radioArtwork by mutableStateOf<android.net.Uri?>(null)
    private var radioCoverId by mutableStateOf<String?>(null)

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh(player)
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            browser?.let(::refresh)
        }
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = Preferences.setShuffleModeEnabled(shuffleModeEnabled)
        override fun onRepeatModeChanged(repeatMode: Int) = Preferences.setRepeatMode(repeatMode)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        viewModel = ViewModelProvider(requireActivity())[PlayerBottomSheetViewModel::class.java]
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val media by viewModel.liveMedia.observeAsState()
                val queue by viewModel.queueSong.observeAsState()
                val queueItems = queue?.map { it as Child }.orEmpty()
                val favorite = media?.let { FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, it.id, it.starred != null) } ?: false
                // Posición: se lee del reproductor cada medio segundo mientras suena.
                LaunchedEffect(ui.playing) {
                    while (ui.playing) {
                        browser?.let { ui = ui.copy(positionMs = it.currentPosition.coerceAtLeast(0), durationMs = it.duration.coerceAtLeast(0)) }
                        delay(500)
                    }
                }
                ScreenTheme {
                    PlayerScreen(ui.copy(favorite = favorite), this@PlayerControllerFragment) { modifier ->
                        androidx.compose.foundation.layout.Box(modifier) {
                            NowPlayingArtworkPager(
                                queue = queueItems,
                                currentIndex = currentIndex,
                                isRadio = ui.isRadio,
                                radioArtworkUri = radioArtwork,
                                radioCoverArtId = radioCoverId,
                                onPageSelected = { page -> selectPage(page, queueItems) },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // La velocidad elegida llega como resultado, también si el diálogo se recreó al girar.
        requireActivity().supportFragmentManager.setFragmentResultListener(PlaybackSpeedDialog.RESULT_KEY, viewLifecycleOwner) { _, result ->
            applySpeed(result.getFloat(PlaybackSpeedDialog.RESULT_SPEED, Preferences.getPlaybackSpeed()))
        }
    }

    override fun onStart() {
        super.onStart()
        val future = MediaBrowser.Builder(requireContext(), SessionToken(requireContext(), ComponentName(requireContext(), MediaService::class.java))).buildAsync()
        browserFuture = future
        future.addListener({
            val b = runCatching { future.get() }.getOrNull() ?: return@addListener
            if (browserFuture !== future) return@addListener
            browser = b
            b.shuffleModeEnabled = Preferences.isShuffleModeEnabled()
            b.repeatMode = Preferences.getRepeatMode()
            b.setPlaybackParameters(parameters(Preferences.getPlaybackSpeed()))
            b.addListener(listener)
            refresh(b)
        }, MoreExecutors.directExecutor())
        SleepTimerManager.getInstance().setTickListener { refreshSleep() }
        refreshSleep()
    }

    override fun onStop() {
        SleepTimerManager.getInstance().setTickListener(null)
        browser?.removeListener(listener)
        browser = null
        browserFuture?.let { MediaBrowser.releaseFuture(it) }
        browserFuture = null
        super.onStop()
    }

    /** Lo llama la hoja del reproductor; sin páginas que cambiar, no hace nada. */
    fun goToControllerPage() {}

    fun updateQueueButtonTint(isQueueActive: Boolean) {
        ui = ui.copy(queueOpen = isQueueActive)
    }

    private fun refresh(player: Player) {
        val md = player.mediaMetadata
        metadata = md
        val extras = md.extras
        val radio = extras?.getString("type") == Constants.MEDIA_TYPE_RADIO
        val (title, subtitle) = if (radio) radioTexts(md) else songTexts(md)
        currentIndex = player.currentMediaItemIndex.coerceAtLeast(0)
        radioArtwork = if (radio) md.artworkUri else null
        radioCoverId = if (radio) extras?.getString("coverArtId") else null
        ui = ui.copy(
            title = title, subtitle = subtitle, isRadio = radio,
            playing = player.isPlaying, hasMedia = player.mediaItemCount > 0,
            positionMs = player.currentPosition.coerceAtLeast(0), durationMs = player.duration.coerceAtLeast(0),
            shuffle = player.shuffleModeEnabled, repeatMode = player.repeatMode,
        )
    }

    private fun songTexts(md: MediaMetadata): Pair<String, String> {
        val title = md.title?.toString().orEmpty()
        val number = md.trackNumber
        val shown = if (Preferences.getTrackNumberVisible() && number != null) String.format("%02d. %s", number, title) else title
        return shown to md.artist?.toString().orEmpty()
    }

    // Emisora: "Artista - Canción" si la emisora lo da, si no la emisora; debajo, el nombre de la emisora.
    private fun radioTexts(md: MediaMetadata): Pair<String, String> {
        val extras = md.extras
        val station = extras?.getString("stationName", md.artist?.toString().orEmpty()) ?: md.artist?.toString().orEmpty()
        val artist = extras?.getString("radioArtist", "").orEmpty()
        val title = extras?.getString("radioTitle", "").orEmpty()
        val main = when {
            artist.isNotEmpty() && title.isNotEmpty() -> "$artist - $title"
            title.isNotEmpty() -> title
            artist.isNotEmpty() -> artist
            else -> station
        }
        return main to station
    }

    private fun refreshSleep() {
        val timer = SleepTimerManager.getInstance()
        val label = when {
            !timer.isActive -> null
            timer.isEndOfTrack -> getString(R.string.sleep_timer_end_of_track_label)
            else -> timer.remainingFormatted
        }
        ui = ui.copy(sleepLabel = label)
    }

    private fun selectPage(page: Int, queue: List<Child>) {
        if (page !in queue.indices) return
        currentIndex = page
        val b = browser
        if (b != null && b.mediaItemCount > 0 && page < b.mediaItemCount) {
            b.seekToDefaultPosition(page)
            b.play()
        } else {
            MediaManager.startQueue(browserFuture, queue, page)
        }
    }

    private fun parameters(speed: Float): PlaybackParameters {
        val pitch = when {
            !Preferences.isPlaybackSpeedPitchEnabled() -> 1f
            Preferences.isPlaybackSpeedManualPitchEnabled() -> Preferences.getPlaybackSpeedManualPitch()
            else -> speed
        }
        return PlaybackParameters(speed, pitch)
    }

    private fun applySpeed(speed: Float) {
        browser?.setPlaybackParameters(parameters(speed))
    }

    // --- Acciones ---

    override fun playPause() {
        val b = browser ?: return
        if (b.isPlaying) b.pause() else {
            if (b.playbackState == Player.STATE_IDLE) b.prepare()
            if (b.playbackState == Player.STATE_ENDED) b.seekToDefaultPosition()
            b.play()
        }
    }

    override fun previous() { browser?.seekToPrevious() }
    override fun next() { browser?.seekToNext() }
    override fun toggleShuffle() { browser?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }

    override fun cycleRepeat() {
        browser?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    override fun seekTo(ms: Long) {
        browser?.seekTo(ms)
        ui = ui.copy(positionMs = ms)
    }

    override fun toggleFavorite() {
        val media = viewModel.liveMedia.value ?: return
        viewModel.setFavorite(requireContext(), media)
    }

    // Tocar el título abre el álbum y tocar el artista, el artista (los de la pista que suena).
    override fun openAlbum() {
        val album = viewModel.liveAlbum.value ?: return
        if (album.id != metadata.extras?.getString("albumId")) return
        NavHostFragment.findNavController(this).navigate(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album) })
        activity.collapseBottomSheetDelayed()
    }

    override fun openArtist() {
        val artist = viewModel.liveArtist.value ?: return
        if (artist.id != metadata.extras?.getString("artistId")) return
        NavHostFragment.findNavController(this).navigate(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist) })
        activity.collapseBottomSheetDelayed()
    }

    override fun copyText(text: String) {
        if (text.isEmpty()) return
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
        Toast.makeText(requireContext(), getString(R.string.asset_link_copied_toast, text), Toast.LENGTH_SHORT).show()
    }

    override fun sleepTimer() {
        SleepTimerDialog().show(requireActivity().supportFragmentManager, null)
    }

    override fun openQueue() {
        (parentFragment as? PlayerBottomSheetFragment)?.goToQueuePage()
            ?: (requireActivity().supportFragmentManager.findFragmentByTag("PlayerBottomSheet") as? PlayerBottomSheetFragment)?.goToQueuePage()
    }

    override fun songRadio() {
        MediaManager.instantMixFromCurrent(browserFuture)
    }

    override fun addToPlaylist() {
        val song = viewModel.liveMedia.value ?: return
        PlaylistChooserDialog().apply {
            arguments = Bundle().apply { putParcelableArrayList(Constants.TRACKS_OBJECT, arrayListOf(song)) }
        }.show(requireActivity().supportFragmentManager, null)
    }

    override fun download() {
        val song = viewModel.liveMedia.value ?: return
        if (Preferences.getDownloadDirectoryUri() == null) {
            DownloadUtil.getDownloadTracker(requireContext()).download(MappingUtil.mapDownload(song), Download(song))
        } else {
            ExternalAudioWriter.downloadToUserDirectory(requireContext(), song)
        }
    }

    override fun rate() {
        val song = viewModel.liveMedia.value ?: return
        RatingDialog().apply { arguments = Bundle().apply { putParcelable(Constants.TRACK_OBJECT, song) } }
            .show(requireActivity().supportFragmentManager, null)
    }

    override fun playbackSpeed() {
        PlaybackSpeedDialog().show(requireActivity().supportFragmentManager, null)
    }

    override fun trackInfo() {
        TrackInfoDialog.newInstance(metadata, viewModel.liveMedia.value).show(requireActivity().supportFragmentManager, null)
    }
}
