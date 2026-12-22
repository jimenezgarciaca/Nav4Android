package io.github.jimenezgarciaca.nav4android.ui.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.service.MediaService
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.ui.components.NowPlayingArtworkPager
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaylistChooserDialog
import io.github.jimenezgarciaca.nav4android.ui.dialog.SleepTimerDialog
import io.github.jimenezgarciaca.nav4android.ui.dialog.TrackInfoDialog
import io.github.jimenezgarciaca.nav4android.ui.queue.PlayerQueueBridge
import io.github.jimenezgarciaca.nav4android.ui.queue.QueueHost
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.util.SleepTimerManager
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaybackViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.PlayerBottomSheetViewModel
import kotlinx.coroutines.delay

/**
 * El reproductor (R4c, en Compose y sin fragmentos): una sola conexión con el servicio para la barra
 * pequeña, el reproductor desplegado y la cola. Antes eran PlayerBottomSheetFragment (barra pequeña
 * y cola, en vistas) y PlayerControllerFragment (desplegado), cada uno con su conexión.
 *
 * La actividad lo crea, le pasa start y stop de su ciclo de vida y muestra MiniBar y Expanded.
 */
@UnstableApi
class PlayerController(private val activity: MainActivity) : PlayerActions, QueueHost {
    private val viewModel = ViewModelProvider(activity)[PlayerBottomSheetViewModel::class.java]
    private val playbackViewModel = ViewModelProvider(activity)[PlaybackViewModel::class.java]
    private var browserFuture: ListenableFuture<MediaBrowser>? = null
    private var browser: MediaBrowser? = null
    private var metadata: MediaMetadata = MediaMetadata.EMPTY

    var ui by mutableStateOf(PlayerUiState())
        private set
    private var currentIndex by mutableStateOf(0)
    private var radioArtwork by mutableStateOf<Uri?>(null)
    private var radioCoverId by mutableStateOf<String?>(null)
    private var coverArtId by mutableStateOf<String?>(null)
    private var hasNext by mutableStateOf(false)

    /** Desplegado o en la barra pequeña. */
    var expanded by mutableStateOf(false)

    /** La cola guardada: con ella se muestra la barra aunque el servicio aún no la haya cargado. */
    val savedQueue get() = viewModel.queueSong

    val queue = PlayerQueueBridge(this, viewModel, playbackViewModel)

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh(player)
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            browser?.let(::refresh)
        }
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = Preferences.setShuffleModeEnabled(shuffleModeEnabled)
        override fun onRepeatModeChanged(repeatMode: Int) = Preferences.setRepeatMode(repeatMode)
    }

    // --- QueueHost ---
    override val mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>? get() = browserFuture
    override val context: Context get() = activity
    override val viewLifecycleOwner: LifecycleOwner get() = activity
    override val fragmentManager: FragmentManager get() = activity.supportFragmentManager
    override fun onQueueChanged(open: Boolean) {
        ui = ui.copy(queueOpen = open)
    }

    fun start() {
        val future = MediaBrowser.Builder(activity, SessionToken(activity, ComponentName(activity, MediaService::class.java))).buildAsync()
        browserFuture = future
        future.addListener({
            val b = runCatching { future.get() }.getOrNull() ?: return@addListener
            if (browserFuture !== future) return@addListener
            browser = b
            b.shuffleModeEnabled = Preferences.isShuffleModeEnabled()
            b.repeatMode = Preferences.getRepeatMode()
            b.addListener(listener)
            MediaManager.registerPlaybackObserver(future, playbackViewModel)
            refresh(b)
        }, MoreExecutors.directExecutor())
        SleepTimerManager.getInstance().setTickListener { refreshSleep() }
        refreshSleep()
    }

    fun stop() {
        SleepTimerManager.getInstance().setTickListener(null)
        browser?.let {
            it.removeListener(listener)
            MediaManager.onBrowserReleased(it)
        }
        browser = null
        browserFuture?.let { MediaBrowser.releaseFuture(it) }
        browserFuture = null
    }

    fun collapse() {
        if (queue.isQueueOpen) queue.closeQueue()
        expanded = false
    }

    /** Barra pequeña: carátula, título y artista, reproducir y siguiente; un toque o arrastrar hacia arriba la despliega. */
    @Composable
    fun MiniBar(modifier: Modifier = Modifier) {
        val state = ui
        ProgressTicker()
        Column(modifier.fillMaxWidth()
            .clickable { expanded = true }
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(onDragStart = { total = 0f }, onDragEnd = { if (total < -40f) expanded = true }) { _, dy -> total += dy }
            }) {
            val progress = if (!state.isRadio && state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(2.dp), drawStopIndicator = {})
            Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                CoverArt(if (state.isRadio) radioCoverId else coverArtId, Modifier.size(44.dp).clip(RoundedCornerShape(4.dp)), size = 150,
                    placeholderRes = if (state.isRadio) R.drawable.ic_placeholder_radio else R.drawable.ic_placeholder_song, iconSize = 18.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(state.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.subtitle.isNotEmpty()) Text(state.subtitle, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = ::playPause) {
                    Icon(painterResource(if (state.playing) R.drawable.ic_pause else R.drawable.ic_play),
                        contentDescription = stringResource(R.string.player_mini_play_pause))
                }
                IconButton(onClick = ::next, enabled = hasNext || state.isRadio) {
                    Icon(painterResource(R.drawable.ic_skip_next), contentDescription = stringResource(R.string.player_mini_next))
                }
            }
        }
    }

    /** Reproductor desplegado: arriba una flecha para plegarlo (también se pliega arrastrando hacia abajo o con Atrás). */
    @Composable
    fun Expanded() {
        val media by viewModel.liveMedia.observeAsState()
        val queueState by viewModel.queueSong.observeAsState()
        val queueItems = queueState?.map { it as Child }.orEmpty()
        val favorite = media?.let { FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, it.id, it.starred != null) } ?: false
        ProgressTicker()
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().pointerInput(Unit) {
                    var total = 0f
                    detectVerticalDragGestures(onDragStart = { total = 0f }, onDragEnd = { if (total > 80f) collapse() }) { _, dy -> total += dy }
                }) {
                    IconButton(onClick = ::collapse, modifier = Modifier.padding(4.dp)) {
                        Icon(painterResource(R.drawable.ic_expand_more), contentDescription = stringResource(R.string.player_collapse))
                    }
                }
                Box(Modifier.weight(1f)) {
                    PlayerScreen(ui.copy(favorite = favorite), this@PlayerController) { modifier ->
                        Box(modifier) {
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
            queue.Content()
        }
    }

    // Posición: se lee del reproductor cada medio segundo mientras suena.
    @Composable
    private fun ProgressTicker() {
        LaunchedEffect(ui.playing) {
            while (ui.playing) {
                browser?.let { ui = ui.copy(positionMs = it.currentPosition.coerceAtLeast(0), durationMs = it.duration.coerceAtLeast(0)) }
                delay(500)
            }
        }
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
        if (extras != null) {
            val type = extras.getString("type")
            viewModel.setLiveMedia(activity, type, extras.getString("id"))
            viewModel.setLiveAlbum(activity, type, extras.getString("albumId"))
            viewModel.setLiveArtist(activity, type, extras.getString("artistId"))
        }
        coverArtId = extras?.getString("coverArtId")
        hasNext = player.hasNextMediaItem()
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
            timer.isEndOfTrack -> activity.getString(R.string.sleep_timer_end_of_track_label)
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
        viewModel.setFavorite(activity, media)
    }

    // Tocar el título abre el álbum y tocar el artista, el artista (los de la pista que suena).
    override fun openAlbum() {
        val album = viewModel.liveAlbum.value ?: return
        if (album.id != metadata.extras?.getString("albumId")) return
        activity.navController.navigate(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album) })
        collapse()
    }

    override fun openArtist() {
        val artist = viewModel.liveArtist.value ?: return
        if (artist.id != metadata.extras?.getString("artistId")) return
        activity.navController.navigate(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist) })
        collapse()
    }

    override fun copyText(text: String) {
        if (text.isEmpty()) return
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.app_name), text))
        Toast.makeText(activity, activity.getString(R.string.asset_link_copied_toast, text), Toast.LENGTH_SHORT).show()
    }

    override fun sleepTimer() {
        SleepTimerDialog().show(activity.supportFragmentManager, null)
    }

    override fun openQueue() = queue.openQueue()

    override fun songRadio() {
        MediaManager.instantMixFromCurrent(browserFuture)
    }

    override fun addToPlaylist() {
        val song = viewModel.liveMedia.value ?: return
        PlaylistChooserDialog().apply {
            arguments = Bundle().apply { putParcelableArrayList(Constants.TRACKS_OBJECT, arrayListOf(song)) }
        }.show(activity.supportFragmentManager, null)
    }

    override fun download() {
        val song = viewModel.liveMedia.value ?: return
        DownloadUtil.getDownloadTracker(activity).download(MappingUtil.mapDownload(song), Download(song))
        
    }

    override fun trackInfo() {
        TrackInfoDialog.newInstance(metadata).show(activity.supportFragmentManager, null)
    }
}
