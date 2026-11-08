package com.eddyizm.tempus.service

import com.eddyizm.tempus.util.StartupTrace
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.*
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.*
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import com.eddyizm.tempus.App
import com.eddyizm.tempus.R
import com.eddyizm.tempus.repository.QueueRepository
import com.eddyizm.tempus.repository.SimilarRadio
import com.eddyizm.tempus.subsonic.base.ApiResponse
import com.eddyizm.tempus.subsonic.utils.CacheUtil
import com.eddyizm.tempus.ui.activity.MainActivity
import com.eddyizm.tempus.util.*
import com.eddyizm.tempus.util.SleepTimerManager
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

private const val TAG = "BaseMediaService"

@UnstableApi
open class BaseMediaService : MediaLibraryService(), MediaManager.QueueTarget {
    companion object {
        const val ACTION_BIND_EQUALIZER = "com.eddyizm.tempus.service.BIND_EQUALIZER"
        private const val SEEK_INCREMENT_MS = 10_000L
        private const val MAX_SEEK_TO_PREVIOUS_MS = 3_000L
        var activeBrowserCount = 0
    }

    protected lateinit var exoplayer: ExoPlayer
    protected lateinit var mediaLibrarySession: MediaLibrarySession
    protected var sessionCallback: MediaLibrarySession.Callback? = null
    private lateinit var bitmapLoader: SyncBitmapLoader
    private lateinit var networkCallback: CustomNetworkCallback
    private val widgetUpdateHandler = Handler(Looper.getMainLooper())
    private var widgetUpdateScheduled = false
    // Set in onDestroy. restorePlayerFromQueue maps the saved queue on a background thread and
    // posts the player calls back to this handler; if the service is destroyed mid map (the app
    // swiped away during launch), that post must not touch the now released player.
    @Volatile private var serviceDestroyed = false
    private var lastResumeSaveAt = 0L
    // Antes refrescaba también el widget; ahora solo guarda el punto de reanudación durante la reproducción.
    private val widgetUpdateRunnable = object : Runnable {
        override fun run() {
            val player = mediaLibrarySession.player
            if (!player.isPlaying) {
                widgetUpdateScheduled = false
                return
            }
            // Keep the resume point (and server bookmark) live during playback so it
            // never sits stale if a track is let to play without pausing or switching.
            if (!QueueSections.isRadio(player.currentMediaItem)) {
                RadioQueueHolder.updatePosition(player.currentMediaItemIndex, player.currentPosition)
            }
            val now = SystemClock.elapsedRealtime()
            if (now - lastResumeSaveAt >= RESUME_SAVE_INTERVAL_MS) {
                lastResumeSaveAt = now
                MediaManager.setResumePoint(player.currentMediaItem, player.currentPosition)
            }
            widgetUpdateHandler.postDelayed(this, WIDGET_UPDATE_INTERVAL_MS)
        }
    }

    private val radioHeaderCheckExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private var radioHeaderCheckScheduled = false
    private var radioHeaderCheckFuture: ScheduledFuture<*>? = null
    private val radioHeaderCheckRunnable = Runnable {
        checkRadioHttpHeaders()
    }

    private val queueSyncHandler = Handler(Looper.getMainLooper())
    private var hasPlayedSinceRestore = false
    private val queueSyncRunnable = object : Runnable {
        override fun run() {
            if (serviceDestroyed) return
            saveQueueNow()
            if (mediaLibrarySession.player.isPlaying) {
                queueSyncHandler.postDelayed(this, Constants.QUEUE_SYNC_INTERVAL_MS)
            }
        }
    }
    private val binder = LocalBinder()

    open fun playerInitHook() {
        initializeExoPlayer()
        initializeMediaLibrarySession(exoplayer)
        initializePlayerListener(exoplayer)
        initializeSleepTimer()
        setPlayer(null, exoplayer)
    }

    open fun getMediaLibrarySessionCallback(): MediaLibrarySession.Callback {
        return BaseSessionCallback(baseContext, this)
    }

    fun updateMediaItems(player: Player) {
        Log.d(TAG, "update items")
        // Re-resolve per-network stream URLs (maxBitRate/format) for the queue WITHOUT
        // interrupting the currently-playing track. The previous implementation called
        // clearMediaItems() + setMediaItems() over the live player, which discards the
        // active item's forward buffer and forces a re-prepare on every WiFi<->cellular
        // switch — an audible ~0.5s gap (and, on some devices, the failed re-prepare that
        // #682 recovers from). Instead, replace only the non-current items, and only when
        // the resolved URI actually changed, so the active item is never touched while
        // upcoming tracks still pick up the new network's transcoding settings.

        // Threading: the heavy computation (MappingUtil + isDownloaded) runs on a background
        // thread to avoid blocking the main thread. Only items from current+1 onward are
        // processed — already-played items are skipped. replaceMediaItem() is dispatched back
        // to the main thread via widgetUpdateHandler. The guard i < player.mediaItemCount protects
        // against queue changes during the background computation.

        val current = player.currentMediaItemIndex
        if (current == C.INDEX_UNSET) return

        // read all items
        val itemsToProcess = (current + 1 until player.mediaItemCount).map { i ->
            Pair(i, player.getMediaItemAt(i))
        }
        if (itemsToProcess.isEmpty()) return

        val delegate = Executors.newSingleThreadExecutor()
        val executor = MoreExecutors.listeningDecorator(delegate)
        val future: ListenableFuture<List<Pair<Int, MediaItem>>> = executor.submit(Callable {
            itemsToProcess.mapNotNull { (i, old) ->
                val mapped = QueueSections.copyTags(old, MappingUtil.mapMediaItem(old))
                if (mapped.requestMetadata.mediaUri != old.requestMetadata.mediaUri) {
                    Pair(i, mapped)
                } else null
            }
        })
        delegate.shutdown()

        Futures.addCallback(future, object : FutureCallback<List<Pair<Int, MediaItem>>> {
            override fun onSuccess(updates: List<Pair<Int, MediaItem>>) {
                widgetUpdateHandler.post {
                    // Same hazard as restorePlayerFromQueue: the mapping runs on a background
                    // thread, so this post can land after onDestroy released the player.
                    if (serviceDestroyed) return@post
                    updates.forEach { (i, mapped) ->
                        if (i > player.currentMediaItemIndex
                            && i < player.mediaItemCount
                            && player.getMediaItemAt(i).mediaId == mapped.mediaId) {
                            player.replaceMediaItem(i, mapped)
                        }
                    }
                }
            }
            override fun onFailure(t: Throwable) {
                Log.e(TAG, "updateMediaItems failed", t)
            }
        }, MoreExecutors.directExecutor())
    }

    // MediaManager.QueueTarget: null once the service is destroyed, so a queue edit that
    // arrives after that is dropped instead of reaching a released player.
    override fun livePlayer(): Player? = if (serviceDestroyed) null else mediaLibrarySession.player

    private val queueMirror by lazy { QueueMirror(mediaLibrarySession.player, widgetUpdateHandler) }

    // Guarda la última cola de canciones para volver a ella después de una radio.
    private fun rememberSongQueue(player: Player) {
        if (player.mediaItemCount == 0) return
        val items = QueueSections.itemsOf(player)
        if (items.any { QueueSections.isRadio(it) }) return
        RadioQueueHolder.update(items, player.currentMediaItemIndex, player.currentPosition)
    }

    // Comandos de cola que llegan de la interfaz (BaseSessionCallback.onCustomCommand).
    fun moveQueueItem(from: Int, to: Int) {
        if (serviceDestroyed) return
        QueueOps.move(mediaLibrarySession.player, from, to)
    }

    fun shuffleUpcoming() {
        if (serviceDestroyed) return
        QueueOps.shuffleUpcomingOnce(mediaLibrarySession.player)
    }

    /** Vuelve de una radio a la cola de canciones; con [index], empieza por esa canción. */
    fun resumeSongQueue(index: Int) {
        if (serviceDestroyed) return
        val player = mediaLibrarySession.player
        val snapshot = RadioQueueHolder.snapshot
        if (snapshot == null) {
            // Sin copia en memoria (el proceso se reinició): se restaura desde la base de datos.
            player.clearMediaItems()
            restorePlayerFromQueue(player)
            return
        }
        val target = if (index in snapshot.items.indices) index else snapshot.index
        val position = if (target == snapshot.index) snapshot.positionMs else 0L
        player.setMediaItems(snapshot.items, target, position)
        player.prepare()
        player.play()
    }

    fun restorePlayerFromQueue(player: Player) {
        if (player.mediaItemCount > 0) return

        // Map off the main thread: mapMediaItems does a blocking lookup per song, so a
        // large saved queue froze the UI on launch (#600).
        Thread {
            while (ConnectionUtil.pingsOutstanding()) {
                if (serviceDestroyed) return@Thread
                Thread.sleep(25)
            }

            val addressWhenMapped = Preferences.getInUseServerAddress()
            val queueRepository = QueueRepository()
            val mediaItems = QueueSections.mapStoredRows(queueRepository.queueRows)
            if (mediaItems.isEmpty()) return@Thread

            val lastPlayed = try {
                queueRepository.lastPlayedMedia
            } catch (_: Exception) {
                null
            }

            var lastIndex = 0
            var lastPosition = 0L

            if (lastPlayed != null) {
                val found = MappingUtil.indexOfMediaId(mediaItems, lastPlayed.id)
                if (found >= 0) {
                    lastIndex = found
                    lastPosition = MediaManager.resumePosition(lastPlayed)
                }
            }

            widgetUpdateHandler.post {
                // onDestroy may have released the player while this queue was still mapping, and
                // the mediaItemCount check below cannot detect a released player, so bail first.
                if (serviceDestroyed) return@post
                if (player.mediaItemCount > 0) return@post
                if (addressWhenMapped != Preferences.getInUseServerAddress()) {
                    restorePlayerFromQueue(player)
                    return@post
                }
                player.setMediaItems(mediaItems, lastIndex, lastPosition)
                player.prepare()
                queueMirror.markRestored()
            }
        }.start()
    }

    // Elemento que sonaba antes del último cambio de pista (ver onMediaItemTransition).
    private var lastCurrentItem: MediaItem? = null
    private var lastCurrentIndex = C.INDEX_UNSET

    private var lastRadioArtist: String? = null
    private var lastRadioTitle: String? = null

    // Throttle for onPlayerError re-prepare recovery (see #682).
    private var lastPlayerErrorRecoveryMs = 0L
    private val playerErrorRecoveryThrottleMs = 5_000L

    internal var stoppedSinceError = false
    private var restartableUntilMs = 0L
    private val restartAfterErrorWindowMs = 60_000L

    fun initializePlayerListener(player: Player) {
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // A network switch (WiFi <-> mobile) surfaces here as a source/network
                // error. Without recovery the player goes idle and stays silent until the
                // app is restarted (issue #682). Re-prepare to resume from the current
                // position, but only for recoverable IO errors and throttled so a permanent
                // failure (bad URL, auth) can't spin in an endless prepare loop.
                Log.w(TAG, "onPlayerError: ${error.errorCodeName}", error)

                val recoverable = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> true
                    else -> false
                }
                val now = android.os.SystemClock.elapsedRealtime()
                restartableUntilMs = now + restartAfterErrorWindowMs
                if (!recoverable) return
                networkCallback.recheckAfterPlayerError()

                if (!stoppedSinceError && now - lastPlayerErrorRecoveryMs >= playerErrorRecoveryThrottleMs) {
                    lastPlayerErrorRecoveryMs = now
                    player.prepare()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                Log.d(TAG, "onMediaItemTransition" + player.currentMediaItemIndex)
                if (mediaItem == null) return
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                    scheduleQueueSync()
                }
                ReplayGainUtil.applyGain(player, mediaItem)

                // --- Add for AA : Constants.AA_START_INDEX if présent ---
                val extras = mediaItem.mediaMetadata.extras
                val startIndex = extras?.getInt(Constants.AA_START_INDEX, -1) ?: -1
                if (startIndex >= 0 ) {
                    val cleanExtras = Bundle(extras).apply {
                        remove(Constants.AA_START_INDEX)
                    }
                    val newMetadata = mediaItem.mediaMetadata.buildUpon()
                        .setExtras(cleanExtras)
                        .build()
                    val currentIdx = player.currentMediaItemIndex
                    if (player is ExoPlayer && currentIdx != C.INDEX_UNSET) {
                        player.replaceMediaItem(
                            currentIdx,
                            mediaItem.buildUpon().setMediaMetadata(newMetadata).build()
                        )
                    }
                    if (startIndex in 0 until player.mediaItemCount && startIndex != currentIdx) {
                        player.seekTo(startIndex, 0L)
                    }
                }
                // --- End add for AA ---
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK || reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    MediaManager.setLastPlayedTimestamp(mediaItem)
                }

                // Safety net: if a track transition fires while end-of-track is armed
                // (e.g. stream with unknown duration that ended before the poller could
                // trigger the fade), abort any in-progress fade and pause immediately.
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                    SleepTimerManager.getInstance().isEndOfTrack) {
                    SleepTimerManager.getInstance().stopEndOfTrackPoller()
                    SleepTimerManager.getInstance().cancelTimer()
                    player.volume = 1f
                    player.pause()
                }

                // Restart header checks for radio streams when media item changes
                val mediaType = mediaItem.mediaMetadata.extras?.getString("type")
                if (mediaType == Constants.MEDIA_TYPE_RADIO && player.isPlaying) {
                    stopRadioHeaderChecks()
                    scheduleRadioHeaderChecks()
                } else if (mediaType != Constants.MEDIA_TYPE_RADIO) {
                    stopRadioHeaderChecks()
                }

                // Cola en tres partes: lo añadido a mano que acaba de sonar deja de estar
                // pendiente, y lo pendiente vuelve a quedar justo detrás de lo actual (tras
                // "anterior" o al saltar a otra canción).
                val previous = lastCurrentItem
                if (previous != null && previous !== mediaItem) QueueOps.markPlayed(player, previous, lastCurrentIndex)
                QueueOps.normalize(player)
                lastCurrentItem = player.currentMediaItem
                lastCurrentIndex = player.currentMediaItemIndex
                if (!QueueSections.isRadio(player.currentMediaItem)) {
                    RadioQueueHolder.updatePosition(player.currentMediaItemIndex, player.currentPosition)
                }

                QueuePreloader.preload(this@BaseMediaService, player)
                maybeExtendSimilarRadio(player)
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                Log.d(TAG, "onTimelineChanged reason=$reason")
                if (player is ExoPlayer) QueueOps.keepPlaylistOrder(player)
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                    queueMirror.schedule()
                    rememberSongQueue(player)
                }
                try {
                    ReplayGainUtil.prefetchQueueGains(player)
                } catch (t: Throwable) {
                    Log.w(TAG, "prefetchQueueGains failed: $t")
                }
                QueuePreloader.preload(this@BaseMediaService, player)
                if (timeline.isEmpty) return
                val window = Timeline.Window()
                for (i in 0 until timeline.windowCount) {
                    timeline.getWindow(i, window)
                    window.mediaItem.mediaMetadata.artworkUri?.let { bitmapLoader.prewarm(it) }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                Log.d(TAG, "onTracksChanged: " + player.currentMediaItemIndex)
                ReplayGainUtil.setReplayGain(player, tracks)
                val currentMediaItem = player.currentMediaItem
                if (currentMediaItem != null) {
                    val item = MappingUtil.mapMediaItem(currentMediaItem)
                    if (item.mediaMetadata.extras != null)
                        MediaManager.scrobble(item, false)

                    val handled = MediaServiceExtensionRegistry.handler
                        ?.handle(player, currentMediaItem, this@BaseMediaService)
                        ?: false

                    if (player.nextMediaItemIndex == C.INDEX_UNSET) {
                        if (!handled && Preferences.isContinuousPlayEnabled()) {
                            MediaManager.continuousPlay(currentMediaItem, this@BaseMediaService)
                        }
                    }
                }

            }

            override fun onMetadata(metadata: Metadata) {
                // Handle streaming metadata (ICY, ID3) for radio / streaming content
                val currentItem = player.currentMediaItem ?: return
                val extras = currentItem.mediaMetadata.extras
                if (extras?.getString("type") != Constants.MEDIA_TYPE_RADIO) return

                var artist: String? = null
                var title: String? = null

                // Extract metadata from ICY/ID3/Vorbis
                for (i in 0 until metadata.length()) {
                    when (val entry = metadata[i]) {
                        is IcyInfo -> {
                            entry.title?.let { icyTitle ->
                                val parts = icyTitle.split(" - ", limit = 2)
                                if (parts.size == 2) {
                                    artist = parts[0].trim().ifEmpty { null }
                                    title = parts[1].trim().ifEmpty { null }
                                } else {
                                    title = icyTitle.trim().ifEmpty { null }
                                }
                            }
                        }
                        is TextInformationFrame -> {
                            @Suppress("DEPRECATION")
                            val value = entry.value
                            when (entry.id) {
                                "TPE1" -> if (!value.isNullOrBlank()) artist = value
                                "TIT2" -> if (!value.isNullOrBlank()) title = value
                            }
                        }
                        is VorbisComment -> {
                            @Suppress("DEPRECATION")
                            val value = entry.value
                            when (entry.key) {
                                "ARTIST" -> if (!value.isNullOrBlank()) artist = value
                                "TITLE" -> if (!value.isNullOrBlank()) title = value
                            }
                        }
                    }
                }

                if (artist.isNullOrBlank() && title.isNullOrBlank()) return
                if (artist == lastRadioArtist && title == lastRadioTitle) return // Deduplicate
                
                lastRadioArtist = artist
                lastRadioTitle = title

                // Stop HTTP header checks since we have embedded metadata
                stopRadioHeaderChecks()

                val currentIndex = player.currentMediaItemIndex
                if (currentIndex == C.INDEX_UNSET) return

                val metadataBuilder = currentItem.mediaMetadata.buildUpon()
                val newExtras = Bundle(extras ?: Bundle())

                // Store individual values in extras for UI
                artist?.let { newExtras.putString("radioArtist", it) }
                title?.let { newExtras.putString("radioTitle", it) }

                // Get station name (preserve if already set)
                val stationName = extras?.getString("stationName")
                    ?: currentItem.mediaMetadata.title?.toString()
                    ?: ""
                if (stationName.isNotBlank()) {
                    newExtras.putString("stationName", stationName)
                }

                // Format for notification/player: Title = "Artist - Song", Artist = "Station Name"
                val formattedTitle = when {
                    !artist.isNullOrBlank() && !title.isNullOrBlank() -> "$artist - $title"
                    !title.isNullOrBlank() -> title
                    !artist.isNullOrBlank() -> artist
                    else -> stationName
                }

                metadataBuilder.setTitle(formattedTitle)
                if (stationName.isNotBlank()) {
                    metadataBuilder.setArtist(stationName)
                }

                (player as? ExoPlayer)?.let { exo ->
                    exo.replaceMediaItem(currentIndex, currentItem.buildUpon()
                        .setMediaMetadata(metadataBuilder.setExtras(newExtras).build())
                        .build())
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                Log.d(TAG, "onIsPlayingChanged " + player.currentMediaItemIndex + " isPlaying=" + isPlaying)
                if (isPlaying) hasPlayedSinceRestore = true
                if (!isPlaying) {
                    MediaManager.setResumePoint(
                        player.currentMediaItem,
                        player.currentPosition
                    )
                    // Auto-push the queue + position to the server so resume works
                    // without a manual button press.
                    player.currentMediaItem?.mediaId?.let { id ->
                        QueueRepository().savePlayQueueToServer(id, player.currentPosition)
                    }
                } else {
                    MediaManager.scrobble(player.currentMediaItem, false)
                }
                if (isPlaying) {
                    scheduleWidgetUpdates()
                    scheduleRadioHeaderChecks()
                    scheduleQueueSync()
                } else {
                    stopWidgetUpdates()
                    stopRadioHeaderChecks()
                    queueSyncHandler.removeCallbacks(queueSyncRunnable)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                Log.d(TAG, "onPlaybackStateChanged")
                super.onPlaybackStateChanged(playbackState)
                if (playbackState != Player.STATE_IDLE) stoppedSinceError = false
                if (!player.hasNextMediaItem() &&
                    playbackState == Player.STATE_ENDED &&
                    player.mediaMetadata.extras?.getString("type") == Constants.MEDIA_TYPE_MUSIC
                ) {
                    MediaManager.scrobble(player.currentMediaItem, true)
                    MediaManager.saveChronology(player.currentMediaItem)
                    // Last track played to completion - drop it from Continue listening.
                    MediaManager.deleteResumePoint(player.currentMediaItem)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                Log.d(TAG, "onPositionDiscontinuity reason=$reason old=${oldPosition.mediaItemIndex} new=${newPosition.mediaItemIndex}")
                super.onPositionDiscontinuity(oldPosition, newPosition, reason)
                if (reason == Player.DISCONTINUITY_REASON_SEEK) scheduleQueueSync()
                // Save the resume point of the track we're leaving whenever we move to a
                // different track, so coming back to it later resumes where it was. (Pause
                // is handled separately in onIsPlayingChanged; this covers switching tracks
                // while still playing, where no pause fires.) Skip natural auto-transition,
                // where the track already ended, so a finished track doesn't grab a near-end
                // resume point.
                if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex &&
                    reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    oldPosition.mediaItem?.let {
                        MediaManager.setResumePoint(it, oldPosition.positionMs)
                    }
                }

                // Re-apply gain whenever we stay on the same track for any reason
                // except an automatic transition to the next track.
                if (reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION &&
                    oldPosition.mediaItemIndex == newPosition.mediaItemIndex) {
                    // Clear pending gain immediately (main thread) before reapplying.
                    // This pre-empts the same-format gapless promotion in onFlush: if
                    // the decoder ran ahead (endOfStreamPending=true) before the seek,
                    // hasPendingFlushGain being false when onFlush fires ensures we
                    // restore to the correct current-track baseline instead of applying
                    // the next track's gain mid-track.
                    ReplayGainUtil.getAudioProcessor().clearPendingGain()
                    ReplayGainUtil.reapplyCurrentTrackGain(player)
                }

                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    if (oldPosition.mediaItem?.mediaMetadata?.extras?.getString("type") == Constants.MEDIA_TYPE_MUSIC) {
                        MediaManager.scrobble(oldPosition.mediaItem, true)
                        MediaManager.saveChronology(oldPosition.mediaItem)
                    }
                    // The old track played to completion - drop it from Continue listening.
                    MediaManager.deleteResumePoint(oldPosition.mediaItem)

                    if (newPosition.mediaItem?.mediaMetadata?.extras?.getString("type") == Constants.MEDIA_TYPE_MUSIC) {
                        MediaManager.setLastPlayedTimestamp(newPosition.mediaItem)
                    }
                } else if (reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex != newPosition.mediaItemIndex) {
                    // SEEK only: scrobble a genuine user skip, not other index changes such as removing the currently playing track (REMOVE).
                    if (oldPosition.mediaItem?.mediaMetadata?.extras?.getString("type") == Constants.MEDIA_TYPE_MUSIC) {
                        val durationMs = ((oldPosition.mediaItem?.mediaMetadata?.extras?.getInt("duration") ?: 0).toLong()) * 1000L
                        if (MediaManager.meetsScrobbleThreshold(oldPosition.positionMs, durationMs)) {
                            MediaManager.scrobble(oldPosition.mediaItem, true)
                            MediaManager.saveChronology(oldPosition.mediaItem)
                        }
                    }
                }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                Preferences.setShuffleModeEnabled(shuffleModeEnabled)
                // Aleatorio propio: se reordena la lista (ver QueueOps.applyShuffleMode).
                if (player is ExoPlayer) QueueOps.applyShuffleMode(player, shuffleModeEnabled)
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                Preferences.setRepeatMode(repeatMode)
            }
        })
        if (player.isPlaying) {
            scheduleWidgetUpdates()
        }
    }

    // -------------------------------------------------------------------------
    // Sleep timer
    // -------------------------------------------------------------------------

    /**
     * Registers a [SleepTimerManager.ServiceActionListener] on the singleton so
     * that fade-out and pause happen in the service regardless of whether the
     * Fragment is attached. Call once after the player is ready.
     */
    private fun initializeSleepTimer() {
        SleepTimerManager.getInstance().setServiceActionListener(object : SleepTimerManager.ServiceActionListener {
            override fun onTick(expired: Boolean) {
                if (expired) SleepTimerManager.getInstance().startFadeOutThenPause(mediaLibrarySession.player)
            }
            override fun onEndOfTrackArmed() {
                SleepTimerManager.getInstance().armEndOfTrackFadePoller(mediaLibrarySession.player)
            }
        })
        // If end-of-track was already armed when the service restarted (state
        // restored from SharedPreferences), re-arm the poller against the live player.
        if (SleepTimerManager.getInstance().isActive &&
                SleepTimerManager.getInstance().isEndOfTrack) {
            SleepTimerManager.getInstance().armEndOfTrackFadePoller(mediaLibrarySession.player)
        }
    }

    /**
     * Mezcla instantánea desde lo que suena (botón del reproductor, notificación y Android Auto):
     * empieza una radio de música parecida con la canción actual como semilla, sin volver a
     * ponerla. Lo pendiente del origen se sustituye; lo añadido a mano se conserva.
     */
    open fun onInstantMix(session: MediaSession, onComplete: Runnable? = null) {
        val player = session.player
        val currentMediaItem = player.currentMediaItem
        val currentIndex = player.currentMediaItemIndex
        if (currentMediaItem == null || currentIndex == C.INDEX_UNSET || QueueSections.isRadio(currentMediaItem)) {
            onComplete?.run()
            return
        }
        val extras = currentMediaItem.mediaMetadata.extras
        val title = currentMediaItem.mediaMetadata.title?.toString()
        val seed = SimilarRadio.Seed(Constants.SeedType.TRACK, currentMediaItem.mediaId, extras?.getString("artistId"), title)

        val lastIndex = player.mediaItemCount - 1
        val firstContext = currentIndex + 1 + QueueSections.manualCountAfterCurrent(player)
        if (firstContext <= lastIndex) {
            Log.d(TAG, "onInstantMix: remove range from $firstContext to $lastIndex")
            MediaManager.removeRange(this, firstContext, lastIndex + 1)
        }

        val encoded = seed.encode()
        Preferences.setLastInstantMix()
        Preferences.setSimilarRadioSeed(encoded)
        Preferences.setQueueContextTitle(getString(R.string.similar_radio_title, title ?: ""))
        MediaManager.continuousPlayIsRunning.set(true)
        // Mientras llega la primera tanda no se pide otra desde maybeExtendSimilarRadio.
        similarRadioExtending = true
        val items = QueueSections.itemsOf(player)
        val exclude = items.mapTo(HashSet()) { it.mediaId }
        SimilarRadio.next(seed, exclude, extras?.getString("artistId")) { songs ->
            MediaManager.continuousPlayIsRunning.set(false)
            similarRadioExtending = false
            if (!serviceDestroyed && songs.isNotEmpty() && Preferences.getSimilarRadioSeed() == encoded) {
                QueueOps.appendContext(player, MappingUtil.mapMediaItems(songs))
            }
            onComplete?.run()
        }
    }

    private var similarRadioExtending = false

    /** Con la radio de música parecida activa, pide otra tanda desde la semilla al quedar pocas. */
    private fun maybeExtendSimilarRadio(player: Player) {
        val encoded = Preferences.getSimilarRadioSeed() ?: return
        val seed = SimilarRadio.Seed.decode(encoded) ?: return
        if (similarRadioExtending) return
        val current = player.currentMediaItemIndex
        if (current == C.INDEX_UNSET || QueueSections.isRadio(player.currentMediaItem)) return
        if (player.mediaItemCount - 1 - current > SimilarRadio.EXTEND_WHEN_LEFT) return

        // Como la reproducción continua: conserva solo las últimas canciones escuchadas.
        val firstToKeep = current - Preferences.getNumberOfTracksKeepInQueue()
        if (firstToKeep > 0) player.removeMediaItems(0, firstToKeep)

        val items = QueueSections.itemsOf(player)
        val exclude = items.mapTo(HashSet()) { it.mediaId }
        val lastArtist = items.lastOrNull()?.mediaMetadata?.extras?.getString("artistId")
        similarRadioExtending = true
        SimilarRadio.next(seed, exclude, lastArtist) { songs ->
            similarRadioExtending = false
            if (serviceDestroyed || songs.isEmpty()) return@next
            if (Preferences.getSimilarRadioSeed() != encoded) return@next
            Log.d(TAG, "Radio de música parecida: ${songs.size} canciones más")
            QueueOps.appendContext(player, MappingUtil.mapMediaItems(songs))
        }
    }

    fun setPlayer(oldPlayer: Player?, newPlayer: Player) {
        if (oldPlayer === newPlayer) return
        if (oldPlayer != null) {
            val currentQueue = getQueueFromPlayer(oldPlayer)
            val currentIndex = oldPlayer.currentMediaItemIndex
            val currentPosition = oldPlayer.currentPosition
            val isPlaying = oldPlayer.playWhenReady
            oldPlayer.stop()
            newPlayer.setMediaItems(currentQueue, currentIndex, currentPosition)
            newPlayer.playWhenReady = isPlaying
            newPlayer.prepare()
        }
        mediaLibrarySession.player = newPlayer
        (sessionCallback as? BaseSessionCallback)?.handlePlayerChanged(oldPlayer, newPlayer)
    }

    open fun releasePlayers() {
        exoplayer.release()
    }

    fun getQueueFromPlayer(player: Player): List<MediaItem> {
        return (0..player.mediaItemCount - 1).map(player::getMediaItemAt)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession.player

        if (!player.playWhenReady || player.mediaItemCount == 0) {
            // App swiped away while paused - write the final position so the resume
            // point (and server bookmark) reflect exactly where the user stopped.
            if (player.currentMediaItem != null && player.currentPosition > 0) {
                MediaManager.setResumePoint(player.currentMediaItem, player.currentPosition)
            }
            stopSelf()
        }
    }

    override fun onCreate() {
        super.onCreate()
        StartupTrace.mark("Servicio onCreate inicio")

        playerInitHook()
        initializeNetworkListener()
        restorePlayerFromQueue(mediaLibrarySession.player)
        StartupTrace.mark("Servicio onCreate fin")
    }

    override fun onGetSession(controllerInfo: ControllerInfo): MediaLibrarySession {
        return mediaLibrarySession
    }

    override fun onDestroy() {
        QueuePreloader.cancel()
        queueMirror.flush()
        serviceDestroyed = true
        // Process scoped, so it outlives the service unless it is cleared here.
        MediaServiceExtensionRegistry.handler = null
        FavoriteRegistry.onChange = null
        releaseNetworkCallback()
        ReplayGainUtil.release()
        stopWidgetUpdates()
        queueSyncHandler.removeCallbacks(queueSyncRunnable)
        stopRadioHeaderChecks()
        SleepTimerManager.getInstance().stopEndOfTrackPoller()
        SleepTimerManager.getInstance().setServiceActionListener(null)
        radioHeaderCheckExecutor.shutdown()
        if (::bitmapLoader.isInitialized) bitmapLoader.shutdown()
        releasePlayers()
        mediaLibrarySession.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        // Binder local para la pantalla de Ajustes (acceso al reproductor).
        if (intent?.action == ACTION_BIND_EQUALIZER) {
            return binder
        }
        // Otherwise, handle it as a normal MediaLibraryService connection
        return super.onBind(intent)
    }

    private fun initializeExoPlayer() {
        exoplayer = ExoPlayer.Builder(this)
            .setRenderersFactory(getRenderersFactory())
            .setMediaSourceFactory(getMediaSourceFactory())
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setLoadControl(initializeLoadControl())
            // Saltos de 10 s y "anterior" que reinicia la pista si lleva más de 3 s.
            .setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
            .setMaxSeekToPreviousPositionMs(MAX_SEEK_TO_PREVIOUS_MS)
            .build()

        // El orden aleatorio de ExoPlayer es siempre el de la lista; el aleatorio lo aplica
        // QueueOps reordenando la propia lista.
        exoplayer.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(0))
        exoplayer.shuffleModeEnabled = Preferences.isShuffleModeEnabled()
        exoplayer.repeatMode = Preferences.getRepeatMode()
        exoplayer.playbackParameters = getPlaybackParameters(Preferences.getPlaybackSpeed())
    }

    private fun getPlaybackParameters(speed: Float): PlaybackParameters {
        val pitch = if (Preferences.isPlaybackSpeedPitchEnabled()) getAdjustedPitch(speed) else 1.0f
        return PlaybackParameters(speed, pitch)
    }

    private fun getAdjustedPitch(speed: Float): Float {
        return if (Preferences.isPlaybackSpeedManualPitchEnabled()) {
            Preferences.getPlaybackSpeedManualPitch()
        } else {
            speed
        }
    }

    private fun initializeMediaLibrarySession(player: Player) {
        Log.d(TAG, "initializeMediaLibrarySession")
        val sessionIntent = Intent(this, MainActivity::class.java).apply {
            action = Constants.ACTION_OPEN_NOW_PLAYING
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent =
            PendingIntent.getActivity(
                this,
                0,
                sessionIntent,
                FLAG_IMMUTABLE or FLAG_UPDATE_CURRENT
            )

        bitmapLoader = SyncBitmapLoader(applicationContext)

        mediaLibrarySession =
            MediaLibrarySession.Builder(this, player, getMediaLibrarySessionCallback())
                .setSessionActivity(sessionActivityPendingIntent)
                .setPeriodicPositionUpdateEnabled(false)
                .setBitmapLoader(bitmapLoader)
                .build()
    }

    private fun initializeNetworkListener() {
        networkCallback = CustomNetworkCallback()
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
            networkCallback
        )
        updateMediaItems(mediaLibrarySession.player)
    }

    private fun initializeLoadControl(): DefaultLoadControl {
        val preloadSec = Preferences.getSongPreloadBuffer().toLong()
        val preloadMs = TimeUnit.SECONDS.toMillis(preloadSec).toInt()
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                preloadMs,
                preloadMs,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .build()
    }

    private fun releaseNetworkCallback() {
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback)
    }

    private fun scheduleQueueSync() {
        queueSyncHandler.removeCallbacks(queueSyncRunnable)
        val blocked = !Preferences.isSyncronizationEnabled()
        if (blocked) return
        if (!hasPlayedSinceRestore) return
        queueSyncHandler.postDelayed(queueSyncRunnable, QUEUE_SYNC_DEBOUNCE_MS)
    }

    private fun saveQueueNow() {
        val player = mediaLibrarySession.player
        player.currentMediaItem?.mediaId?.let { id ->
            QueueRepository().savePlayQueueToServer(id, player.currentPosition)
        }
    }

    private fun scheduleWidgetUpdates() {
        if (widgetUpdateScheduled) return
        widgetUpdateHandler.postDelayed(widgetUpdateRunnable, WIDGET_UPDATE_INTERVAL_MS)
        widgetUpdateScheduled = true
    }

    private fun stopWidgetUpdates() {
        if (!widgetUpdateScheduled) return
        widgetUpdateHandler.removeCallbacks(widgetUpdateRunnable)
        widgetUpdateScheduled = false
    }

    private fun scheduleRadioHeaderChecks() {
        val player = mediaLibrarySession.player
        val currentItem = player.currentMediaItem ?: return
        val mediaType = currentItem.mediaMetadata.extras?.getString("type")
        if (mediaType != Constants.MEDIA_TYPE_RADIO) return
        
        if (radioHeaderCheckScheduled) return
        
        // Check immediately, then periodically
        checkRadioHttpHeaders()
        radioHeaderCheckFuture = radioHeaderCheckExecutor.scheduleWithFixedDelay(
            radioHeaderCheckRunnable,
            RADIO_HEADER_CHECK_INTERVAL_SECONDS,
            RADIO_HEADER_CHECK_INTERVAL_SECONDS,
            TimeUnit.SECONDS
        )
        radioHeaderCheckScheduled = true
    }

    private fun stopRadioHeaderChecks() {
        if (!radioHeaderCheckScheduled) return
        radioHeaderCheckFuture?.cancel(false)
        radioHeaderCheckFuture = null
        radioHeaderCheckScheduled = false
    }

    private fun checkRadioHttpHeaders() {
        val player = mediaLibrarySession.player
        val currentItem = player.currentMediaItem ?: return
        val extras = currentItem.mediaMetadata.extras
        val mediaType = extras?.getString("type")
        if (mediaType != Constants.MEDIA_TYPE_RADIO) return
        
        // Skip if we already have embedded metadata (ICY/ID3) - HTTP headers are only fallback
        val hasEmbeddedMetadata = !currentItem.mediaMetadata.artist.isNullOrBlank() ||
                !currentItem.mediaMetadata.title.isNullOrBlank() ||
                (!extras.getString("radioArtist").isNullOrBlank()) ||
                (!extras.getString("radioTitle").isNullOrBlank())
        if (hasEmbeddedMetadata) return
        
        val streamUrl = extras?.getString("uri") ?: currentItem.requestMetadata.mediaUri?.toString()
        if (streamUrl.isNullOrBlank()) return

        try {
            val url = URL(streamUrl)
            val connection = url.openConnection() as? HttpURLConnection ?: return
            
            // Only try HEAD request (lightweight) - skip GET fallback as it's unreliable
            connection.requestMethod = "HEAD"
            connection.setRequestProperty("Icy-MetaData", "1")
            connection.setRequestProperty("User-Agent", "Nav4Android/1.0")
            connection.connectTimeout = 3000 // Reduced timeout
            connection.readTimeout = 3000
            
            connection.connect()
            
            if (connection.responseCode >= 400) {
                connection.disconnect()
                return
            }
            
            // Check for metadata in HTTP headers
            val streamTitle = connection.getHeaderField("icy-name")
                ?: connection.getHeaderField("StreamTitle")
                ?: connection.getHeaderField("stream-title")
            
            connection.disconnect()
            
            if (!streamTitle.isNullOrBlank()) {
                processStreamTitle(streamTitle, player)
            }
        } catch (e: Exception) {
            // Silently fail - this is a fallback mechanism, ICY metadata is primary
        }
    }
    
    private fun processStreamTitle(streamTitle: String, player: Player) {
        // Parse "Artist - Title" format
        val parts = streamTitle.split(" - ", limit = 2)
        val artist = if (parts.size == 2) parts[0].trim().ifEmpty { null } else null
        val title = if (parts.size == 2) parts[1].trim().ifEmpty { null } else streamTitle.trim().ifEmpty { null }
        
        if (artist.isNullOrBlank() && title.isNullOrBlank()) return
        if (artist == lastRadioArtist && title == lastRadioTitle) return // Deduplicate
        
        lastRadioArtist = artist
        lastRadioTitle = title
        
        // Update on main thread
        widgetUpdateHandler.post {
            val currentItemNow = player.currentMediaItem ?: return@post
            val currentIndex = player.currentMediaItemIndex
            if (currentIndex == C.INDEX_UNSET) return@post
            
            val currentExtras = currentItemNow.mediaMetadata.extras
            if (currentExtras?.getString("type") != Constants.MEDIA_TYPE_RADIO) return@post
            
            // Double-check we still don't have embedded metadata (might have arrived since check)
            val hasEmbeddedMetadata = !currentItemNow.mediaMetadata.artist.isNullOrBlank() ||
                    !currentItemNow.mediaMetadata.title.isNullOrBlank() ||
                    (!currentExtras.getString("radioArtist").isNullOrBlank()) ||
                    (!currentExtras.getString("radioTitle").isNullOrBlank())
            if (hasEmbeddedMetadata) return@post
            
            val metadataBuilder = currentItemNow.mediaMetadata.buildUpon()
            val newExtras = Bundle(currentExtras ?: Bundle())
            
            // Store individual values in extras for UI
            artist?.let { newExtras.putString("radioArtist", it) }
            title?.let { newExtras.putString("radioTitle", it) }
            
            // Get station name (preserve if already set)
            val stationName = currentExtras?.getString("stationName")
                ?: currentItemNow.mediaMetadata.title?.toString()
                ?: ""
            if (stationName.isNotBlank()) {
                newExtras.putString("stationName", stationName)
            }
            
            // Format for notification/player: Title = "Artist - Song", Artist = "Station Name"
            val formattedTitle = when {
                !artist.isNullOrBlank() && !title.isNullOrBlank() -> "$artist - $title"
                !title.isNullOrBlank() -> title
                !artist.isNullOrBlank() -> artist
                else -> stationName
            }
            
            metadataBuilder.setTitle(formattedTitle)
            if (stationName.isNotBlank()) {
                metadataBuilder.setArtist(stationName)
            }
            metadataBuilder.setExtras(newExtras)
            
            (player as? ExoPlayer)?.let { exo ->
                exo.replaceMediaItem(currentIndex, currentItemNow.buildUpon()
                    .setMediaMetadata(metadataBuilder.build())
                    .build())
            }
        }
    }

    private fun getRenderersFactory(): DefaultRenderersFactory {
        val extensionRendererMode = if (DownloadUtil.useExtensionRenderers())
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        else
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF

        return object : DefaultRenderersFactory(this) {
            init {
                setExtensionRendererMode(extensionRendererMode)
            }

            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf<AudioProcessor>(ReplayGainUtil.getAudioProcessor()))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
                    .build()
            }
        }
    }

    private fun getMediaSourceFactory(): MediaSource.Factory = DynamicMediaSourceFactory(this)

    private inner class CustomNetworkCallback : ConnectivityManager.NetworkCallback() {
        @Volatile
        private var lastTransport = MusicUtil.getActiveTransport()

        @Volatile
        private var lastNetwork: Network? = null

        private fun recheckAddress(network: Network, transport: Int, networkChanged: Boolean) {
            val server = Preferences.getServer()
            val local = Preferences.getLocalAddress()
            if (server.isNullOrEmpty() || local.isNullOrEmpty() || server == local || ConnectionUtil.isPingDeferred()) return

            val onLocal = Preferences.isInUseServerAddressLocal()
            App.getSubsonicClientInstance(local).systemClient.ping().enqueue(object : Callback<ApiResponse> {
                override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                    onPinged(response.isSuccessful && response.body() != null)
                }

                override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
                    onPinged(false)
                }

                private fun onPinged(answered: Boolean) {
                    val needsSwitch = answered != onLocal
                    if (needsSwitch || networkChanged) switchAddress(network, transport, onLocal, server, local, needsSwitch)
                }
            })
        }

        fun recheckAfterPlayerError() {
            val network = lastNetwork ?: return
            recheckAddress(network, lastTransport, false)
        }

        private fun switchAddress(network: Network, transport: Int, fromLocal: Boolean, server: String, local: String, needsSwitch: Boolean) {
            widgetUpdateHandler.post {
                if (serviceDestroyed || network != lastNetwork || transport != lastTransport ||
                    !CacheUtil.isConnected() || ConnectionUtil.isPingDeferred() ||
                    Preferences.getServer() != server || Preferences.getLocalAddress() != local) return@post

                if (needsSwitch && Preferences.isInUseServerAddressLocal() == fromLocal) {
                    if (fromLocal) {
                        Log.d(TAG, "Local server address unreachable, switching")
                        Preferences.setServerSwitchableTimer()
                        ConnectionUtil.useServerAddress(server)
                    } else {
                        Log.d(TAG, "Local server address answered, switching")
                        ConnectionUtil.useServerAddress(local)
                    }
                }
                restartIfFailed()
            }
        }

        private fun restartIfFailed() {
            lastPlayerErrorRecoveryMs = 0L

            val player = mediaLibrarySession.player
            if (player === exoplayer && player.playbackState == Player.STATE_IDLE && player.playerError != null && !stoppedSinceError) {
                if (SystemClock.elapsedRealtime() < restartableUntilMs) player.prepare()
                else Log.d(TAG, "Player error is too old to restart")
            }
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            val transport = MusicUtil.transportOf(networkCapabilities)
            val transportChanged = transport != lastTransport
            if (network == lastNetwork && !transportChanged) return
            lastNetwork = network
            lastTransport = transport

            recheckAddress(network, transport, true)
            if (!transportChanged) return

            val resolvable = transport == NetworkCapabilities.TRANSPORT_WIFI ||
                    transport == NetworkCapabilities.TRANSPORT_CELLULAR
            if (resolvable) MusicUtil.primeActiveTransport(transport)

            widgetUpdateHandler.post {
                if (serviceDestroyed) return@post
                if (resolvable) updateMediaItems(mediaLibrarySession.player)
                QueuePreloader.preload(this@BaseMediaService, mediaLibrarySession.player)
            }
        }
    }

    inner class LocalBinder : Binder() {
        fun getPlayer(): ExoPlayer {
            return exoplayer
        }    }
}
private const val QUEUE_SYNC_DEBOUNCE_MS = 2000L
// Delay after the last skip/seek/play before saving; each new trigger restarts it,
// so skipping several songs in quick succession causes only one save.
private const val WIDGET_UPDATE_INTERVAL_MS = 1000L
// How often to re-persist the resume point (and server bookmark) during playback, so a
// force-close or stop mid-playback still lands within a few seconds of where you were.
private const val RESUME_SAVE_INTERVAL_MS = 15000L
private const val RADIO_HEADER_CHECK_INTERVAL_SECONDS = 30L // Reduced frequency - only fallback when ICY fails
