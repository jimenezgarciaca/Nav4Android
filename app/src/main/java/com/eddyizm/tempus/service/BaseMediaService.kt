package com.eddyizm.tempus.service

import com.eddyizm.tempus.util.StartupTrace
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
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
import android.widget.Toast
import com.eddyizm.tempus.R
import com.eddyizm.tempus.repository.QueueRepository
import com.eddyizm.tempus.repository.SimilarRadio
import com.eddyizm.tempus.ui.activity.MainActivity
import com.eddyizm.tempus.util.*
import com.eddyizm.tempus.util.SleepTimerManager
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Callable
import java.util.concurrent.Executors

private const val TAG = "BaseMediaService"

@UnstableApi
abstract class BaseMediaService : MediaLibraryService(), MediaManager.QueueTarget {
    companion object {
        private const val SEEK_INCREMENT_MS = 10_000L
        private const val MAX_SEEK_TO_PREVIOUS_MS = 3_000L
        // Carátulas que se precargan: la actual y las siguientes.
        private const val ARTWORK_AHEAD = 3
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
            // Keep the resume point live during playback so it never sits stale if a
            // track is let to play without pausing or switching.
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

    open fun playerInitHook() {
        initializeExoPlayer()
        initializeMediaLibrarySession(exoplayer)
        initializePlayerListener(exoplayer)
        initializeSleepTimer()
    }

    // Lo da el flavor (MediaService), con la navegación de Android Auto.
    abstract fun getMediaLibrarySessionCallback(): MediaLibrarySession.Callback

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
    // Nombre de la cola que muestran Android Auto y la notificación: el origen (álbum, lista,
    // radio…) o "Cola". Sin él, Android Auto pone su propio texto.
    private fun updateQueueTitle(player: Player) {
        val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
        val title = QueueSections.contextTitleOf(items) ?: getString(R.string.aa_queue_title)
        if (player.playlistMetadata.title?.toString() != title) {
            player.playlistMetadata = androidx.media3.common.MediaMetadata.Builder().setTitle(title).build()
        }
    }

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
            // Sin copia en memoria (el proceso se reinició): se restaura desde la base de datos,
            // empezando por la canción pulsada y sonando, igual que con la copia.
            player.clearMediaItems()
            restorePlayerFromQueue(player, index, true)
            return
        }
        val target = if (index in snapshot.items.indices) index else snapshot.index
        val position = if (target == snapshot.index) snapshot.positionMs else 0L
        player.setMediaItems(snapshot.items, target, position)
        player.prepare()
        player.play()
    }

    /**
     * Restaura la cola guardada. Sin [startIndex] válido, por la última canción escuchada y en
     * su posición; con [play], empieza a sonar.
     */
    fun restorePlayerFromQueue(player: Player, startIndex: Int = -1, play: Boolean = false) {
        if (player.mediaItemCount > 0) return

        // Map off the main thread: mapMediaItems does a blocking lookup per song, so a
        // large saved queue froze the UI on launch (#600).
        Thread {
            while (ConnectionUtil.pingsOutstanding()) {
                if (serviceDestroyed) return@Thread
                Thread.sleep(25)
            }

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
            if (startIndex in mediaItems.indices && startIndex != lastIndex) {
                lastIndex = startIndex
                lastPosition = 0L
            }

            widgetUpdateHandler.post {
                // onDestroy may have released the player while this queue was still mapping, and
                // the mediaItemCount check below cannot detect a released player, so bail first.
                if (serviceDestroyed) return@post
                if (player.mediaItemCount > 0) return@post
                player.setMediaItems(mediaItems, lastIndex, lastPosition)
                player.prepare()
                if (play) player.play()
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
    // Reintentos seguidos tras errores de red, con tope. Cada reintento vuelve a BUFFERING con
    // playWhenReady, y ExoPlayer mantiene entonces el bloqueo de activación y el de Wi-Fi: sin
    // tope, un servidor inalcanzable que falla por tiempo de espera (8 s, más que el intervalo
    // de 5 s) se reintentaba sin fin, con la CPU y la radio despiertas todo el día. Se vuelve a
    // intentar al cambiar la red (restartIfFailed) o al darle a reproducir.
    private var consecutiveRecoveries = 0
    private val maxConsecutiveRecoveries = 3

    internal var stoppedSinceError = false
    private var restartableUntilMs = 0L
    private val restartAfterErrorWindowMs = 60_000L

    // Canción que terminó la cola: ya se contó (scrobble) y su posición quedó a 0 en STATE_ENDED,
    // así que saltar después a otra no debe volver a contarla ni guardar su final.
    private var endedItemId: String? = null

    // Tras un salto dentro de la pista se borra la ganancia preparada para la siguiente; se vuelve
    // a preparar en el siguiente STATE_READY, cuando el procesador ya se ha vaciado.
    private var requeueGainWhenReady = false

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

                if (stoppedSinceError) return
                if (consecutiveRecoveries >= maxConsecutiveRecoveries) {
                    Log.w(TAG, "onPlayerError: sin más reintentos hasta que cambie la red")
                    return
                }
                if (now - lastPlayerErrorRecoveryMs >= playerErrorRecoveryThrottleMs) {
                    consecutiveRecoveries++
                    lastPlayerErrorRecoveryMs = now
                    player.prepare()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                Log.d(TAG, "onMediaItemTransition" + player.currentMediaItemIndex)
                if (mediaItem == null) return
                ReplayGainUtil.applyGain(player, mediaItem)
                // La precarga de ganancias solo mira las próximas pistas: se mueve con la cola.
                try {
                    ReplayGainUtil.prefetchQueueGains(player)
                } catch (t: Throwable) {
                    Log.w(TAG, "prefetchQueueGains failed: $t")
                }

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

                prewarmArtwork(player)
                maybeExtendSimilarRadio(player)
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                Log.d(TAG, "onTimelineChanged reason=$reason")
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                    queueMirror.schedule()
                    rememberSongQueue(player)
                    updateQueueTitle(player)
                }
                try {
                    ReplayGainUtil.prefetchQueueGains(player)
                } catch (t: Throwable) {
                    Log.w(TAG, "prefetchQueueGains failed: $t")
                }
                prewarmArtwork(player)
            }

            override fun onTracksChanged(tracks: Tracks) {
                Log.d(TAG, "onTracksChanged: " + player.currentMediaItemIndex)
                ReplayGainUtil.setReplayGain(player, tracks)
                val currentMediaItem = player.currentMediaItem
                if (currentMediaItem != null) {
                    // El elemento ya trae en sus extras el id que necesita el scrobble; volver a
                    // mapearlo aquí leía la base de datos en el hilo principal.
                    MediaManager.scrobble(currentMediaItem, false)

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

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // Radio en directo en pausa: se suelta la conexión. Si no, ExoPlayer seguía
                // descargando una emisión que ya no se iba a oír, y al reanudar sonaba con
                // retraso. Al darle a reproducir, la sesión la prepara de nuevo y entra en directo.
                if (!playWhenReady && player.playbackState != Player.STATE_IDLE &&
                    QueueSections.isRadio(player.currentMediaItem)) {
                    player.stop()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                Log.d(TAG, "onIsPlayingChanged " + player.currentMediaItemIndex + " isPlaying=" + isPlaying)
                if (!isPlaying) {
                    saveCurrentResumePoint(player)
                } else {
                    consecutiveRecoveries = 0
                    MediaManager.scrobble(player.currentMediaItem, false)
                }
                if (isPlaying) {
                    scheduleWidgetUpdates()
                } else {
                    stopWidgetUpdates()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                Log.d(TAG, "onPlaybackStateChanged")
                super.onPlaybackStateChanged(playbackState)
                if (playbackState != Player.STATE_IDLE) stoppedSinceError = false
                if (playbackState == Player.STATE_READY && requeueGainWhenReady) {
                    requeueGainWhenReady = false
                    ReplayGainUtil.queueNextTrackGain(player)
                }
                if (!player.hasNextMediaItem() && playbackState == Player.STATE_ENDED) {
                    val item = player.currentMediaItem
                    if (player.mediaMetadata.extras?.getString("type") == Constants.MEDIA_TYPE_MUSIC) {
                        MediaManager.scrobble(item, true)
                        MediaManager.saveChronology(item)
                    }
                    endedItemId = item?.mediaId
                    // Cola terminada: la próxima vez la última canción empieza desde el principio,
                    // no en su final.
                    MediaManager.setResumePoint(item, 0L)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                Log.d(TAG, "onPositionDiscontinuity reason=$reason old=${oldPosition.mediaItemIndex} new=${newPosition.mediaItemIndex}")
                super.onPositionDiscontinuity(oldPosition, newPosition, reason)
                // La canción que terminó la cola ya se contó y quedó a 0 (onPlaybackStateChanged).
                val leavingEndedItem = endedItemId != null && oldPosition.mediaItem?.mediaId == endedItemId
                endedItemId = null
                // Save the resume point of the track we're leaving whenever we move to a
                // different track, so coming back to it later resumes where it was. (Pause
                // is handled separately in onIsPlayingChanged; this covers switching tracks
                // while still playing, where no pause fires.) Skip natural auto-transition,
                // where the track already ended, so a finished track doesn't grab a near-end
                // resume point.
                if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex &&
                    reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION && !leavingEndedItem) {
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
                    // Sin esto la siguiente pista empezaría con la ganancia de esta.
                    requeueGainWhenReady = true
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
                    if (!leavingEndedItem &&
                        oldPosition.mediaItem?.mediaMetadata?.extras?.getString("type") == Constants.MEDIA_TYPE_MUSIC) {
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
        val encoded = seed.encode()
        // Si mientras llega la tanda se pone otra cosa, la mezcla se descarta.
        val seedBefore = Preferences.getSimilarRadioSeed()

        MediaManager.continuousPlayIsRunning.set(true)
        // Mientras llega la primera tanda no se pide otra desde maybeExtendSimilarRadio.
        similarRadioExtending = true
        val finish = {
            MediaManager.continuousPlayIsRunning.set(false)
            similarRadioExtending = false
            onComplete?.run()
        }
        // Se excluye lo que se conserva (hasta lo añadido a mano), no lo pendiente que se sustituirá.
        val kept = currentIndex + 1 + QueueSections.manualCountAfterCurrent(player)
        val exclude = QueueSections.itemsOf(player).take(kept).mapTo(HashSet()) { it.mediaId }
        SimilarRadio.next(seed, exclude, extras?.getString("artistId")) { songs ->
            if (serviceDestroyed || songs.isEmpty()) {
                finish()
                if (!serviceDestroyed) {
                    Toast.makeText(this, getString(R.string.radio_empty, title ?: ""), Toast.LENGTH_LONG).show()
                }
                return@next
            }
            // El mapeo consulta la base de datos por canción: fuera del hilo principal.
            MediaManager.mapInBackground(songs) { items ->
                finish()
                val current = player.currentMediaItemIndex
                if (serviceDestroyed || items.isEmpty() || current == C.INDEX_UNSET ||
                    player.currentMediaItem?.mediaId != seed.id ||
                    Preferences.getSimilarRadioSeed() != seedBefore) return@mapInBackground
                // Lo pendiente del origen solo se sustituye cuando ya hay recambio: si la petición
                // falla, la cola sigue igual y la reproducción continua puede actuar.
                val firstContext = current + 1 + QueueSections.manualCountAfterCurrent(player)
                MediaManager.removeRange(this, firstContext, player.mediaItemCount)
                Preferences.setLastInstantMix()
                Preferences.setSimilarRadioSeed(encoded)
                Preferences.setQueueContextTitle(getString(R.string.radio_title, title ?: ""))
                QueueOps.appendContext(player, items)
            }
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
            if (serviceDestroyed || songs.isEmpty() || Preferences.getSimilarRadioSeed() != encoded) {
                similarRadioExtending = false
                return@next
            }
            // El mapeo consulta la base de datos por canción: fuera del hilo principal.
            MediaManager.mapInBackground(songs) { items ->
                similarRadioExtending = false
                if (serviceDestroyed || Preferences.getSimilarRadioSeed() != encoded) return@mapInBackground
                Log.d(TAG, "Radio de música parecida: ${items.size} canciones más")
                QueueOps.appendContext(player, items)
            }
        }
    }

    // Carátulas de la canción actual y de las siguientes, para que la notificación y Android Auto
    // las tengan al cambiar de pista. La lista es el orden de reproducción (ver QueueOps).
    private fun prewarmArtwork(player: Player) {
        val current = player.currentMediaItemIndex
        if (current == C.INDEX_UNSET) return
        val last = minOf(player.mediaItemCount - 1, current + ARTWORK_AHEAD)
        for (i in current..last) {
            player.getMediaItemAt(i).mediaMetadata.artworkUri?.let { bitmapLoader.prewarm(it) }
        }
    }

    // Con la cola terminada no se guarda: la posición sería el final de la última canción (en
    // STATE_ENDED ya se dejó a 0).
    private fun saveCurrentResumePoint(player: Player) {
        if (player.playbackState == Player.STATE_ENDED) return
        MediaManager.setResumePoint(player.currentMediaItem, player.currentPosition)
    }

    open fun releasePlayers() {
        exoplayer.release()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession.player

        if (!player.playWhenReady || player.mediaItemCount == 0) {
            // App swiped away while paused - write the final position so the resume
            // point reflects exactly where the user stopped.
            if (player.currentMediaItem != null && player.currentPosition > 0) {
                saveCurrentResumePoint(player)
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
        queueMirror.flush()
        serviceDestroyed = true
        // Process scoped, so it outlives the service unless it is cleared here.
        MediaServiceExtensionRegistry.handler = null
        FavoriteRegistry.onChange = null
        releaseNetworkCallback()
        ReplayGainUtil.release()
        stopWidgetUpdates()
        SleepTimerManager.getInstance().stopEndOfTrackPoller()
        SleepTimerManager.getInstance().setServiceActionListener(null)
        if (::bitmapLoader.isInitialized) bitmapLoader.shutdown()
        releasePlayers()
        mediaLibrarySession.release()
        super.onDestroy()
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

    // Carga a ráfagas: llena hasta 10 min o 32 MB por delante y no vuelve a pedir datos hasta
    // bajar de 30 s. Con mínimo igual a máximo (60 s y 60 s) la carga era un goteo continuo que
    // no dejaba dormir la radio Wi-Fi o móvil en toda la reproducción. Con ahorro de datos, las
    // ráfagas son menores para no descargar de más si se salta la canción.
    private fun initializeLoadControl(): DefaultLoadControl {
        val dataSaving = Preferences.isDataSavingMode()
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                MIN_BUFFER_MS,
                if (dataSaving) MAX_BUFFER_DATA_SAVING_MS else MAX_BUFFER_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .setTargetBufferBytes(if (dataSaving) TARGET_BUFFER_BYTES_DATA_SAVING else TARGET_BUFFER_BYTES)
            .build()
    }

    private fun releaseNetworkCallback() {
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback)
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

        @Volatile
        private var lastValidated = false

        // En Android 7 onAvailable no siempre va seguido de onCapabilitiesChanged.
        override fun onAvailable(network: Network) {
            widgetUpdateHandler.post { if (!serviceDestroyed) restartIfFailed() }
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            val transport = MusicUtil.transportOf(networkCapabilities)
            val validated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val transportChanged = transport != lastTransport
            val networkChanged = network != lastNetwork
            // Una red puede llegar antes de tener salida a internet; se reintenta también cuando la consigue.
            val becameValidated = validated && !lastValidated
            lastNetwork = network
            lastTransport = transport
            lastValidated = validated
            if (!networkChanged && !transportChanged && !becameValidated) return

            val resolvable = transportChanged && (transport == NetworkCapabilities.TRANSPORT_WIFI ||
                    transport == NetworkCapabilities.TRANSPORT_CELLULAR)
            if (resolvable) MusicUtil.primeActiveTransport(transport)

            widgetUpdateHandler.post {
                if (serviceDestroyed) return@post
                if (resolvable) updateMediaItems(mediaLibrarySession.player)
                // Vuelve la red: se reanuda lo que se paró por un error de red.
                restartIfFailed()
            }
        }
    }

    private fun restartIfFailed() {
        lastPlayerErrorRecoveryMs = 0L
        consecutiveRecoveries = 0

        val player = mediaLibrarySession.player
        if (player.playbackState == Player.STATE_IDLE && player.playerError != null && !stoppedSinceError) {
            if (SystemClock.elapsedRealtime() < restartableUntilMs) player.prepare()
            else Log.d(TAG, "Player error is too old to restart")
        }
    }
}
// Cada 5 s: solo guarda la posición para reanudar (antes refrescaba también el widget cada segundo).
private const val WIDGET_UPDATE_INTERVAL_MS = 5000L
private const val MIN_BUFFER_MS = 30_000
private const val MAX_BUFFER_MS = 600_000
private const val MAX_BUFFER_DATA_SAVING_MS = 120_000
private const val TARGET_BUFFER_BYTES = 32 * 1024 * 1024
private const val TARGET_BUFFER_BYTES_DATA_SAVING = 8 * 1024 * 1024
// How often to re-persist the resume point during playback, so a force-close or stop
// mid-playback still lands within a few seconds of where you were.
private const val RESUME_SAVE_INTERVAL_MS = 15000L
