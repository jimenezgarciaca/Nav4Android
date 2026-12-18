package io.github.jimenezgarciaca.nav4android.service

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Chronology
import io.github.jimenezgarciaca.nav4android.model.Queue
import io.github.jimenezgarciaca.nav4android.repository.ChronologyRepository
import io.github.jimenezgarciaca.nav4android.repository.QueueRepository
import io.github.jimenezgarciaca.nav4android.repository.SimilarRadio
import io.github.jimenezgarciaca.nav4android.repository.SongRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.InternetRadioStation
import io.github.jimenezgarciaca.nav4android.util.ConnectionUtil
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaybackViewModel
import java.lang.ref.WeakReference
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object MediaManager {
    private const val TAG = "MediaManager"

    private var attachedBrowserRef = WeakReference<MediaBrowser>(null)

    @JvmField
    val continuousPlayIsRunning = AtomicBoolean(false)

    private val backgroundExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /**
     * Where a queue edit is applied: the service's own player, or a session controller.
     * The service returns null from livePlayer() once it is destroyed, so an edit that
     * arrives after that is dropped instead of reaching a released player.
     */
    fun interface QueueTarget {
        fun livePlayer(): Player?
    }

    @JvmStatic
    fun registerPlaybackObserver(browserFuture: ListenableFuture<MediaBrowser>?, playbackViewModel: PlaybackViewModel) {
        if (browserFuture == null) return

        Futures.addCallback(browserFuture, object : FutureCallback<MediaBrowser> {
            override fun onSuccess(browser: MediaBrowser) {
                if (attachedBrowserRef.get() !== browser) {
                    browser.addListener(object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) {
                            if (events.containsAny(
                                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                                    Player.EVENT_IS_PLAYING_CHANGED,
                                    Player.EVENT_POSITION_DISCONTINUITY,
                                )
                            ) {
                                publish(player, playbackViewModel)
                            }
                        }
                    })
                    attachedBrowserRef = WeakReference(browser)
                }
                publish(browser, playbackViewModel)
            }

            override fun onFailure(t: Throwable) {
                Log.e(TAG, "Failed to get MediaBrowser instance", t)
            }
        }, MoreExecutors.directExecutor())
    }

    private fun publish(player: Player, playbackViewModel: PlaybackViewModel) {
        val current = player.currentMediaItem
        playbackViewModel.update(current?.mediaId, player.currentMediaItemIndex, player.isPlaying)
        playbackViewModel.updateRadio(QueueSections.isRadio(current))
    }

    @JvmStatic
    fun onBrowserReleased(released: MediaBrowser?) {
        if (attachedBrowserRef.get() === released) attachedBrowserRef.clear()
    }

    @JvmStatic
    fun reset(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?) {
        withBrowser(mediaBrowserListenableFuture) { browser ->
            if (browser.isPlaying) browser.pause()
            browser.stop()
            browser.clearMediaItems()
            RadioQueueHolder.clear()
            Preferences.setSimilarRadioSeed(null)
            Preferences.setQueueContextTitle(null)
            clearDatabase()
        }
    }

    @JvmStatic
    fun hide(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?) {
        withBrowser(mediaBrowserListenableFuture) { browser ->
            if (browser.isPlaying) browser.pause()
        }
    }

    @JvmStatic
    fun check(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?) {
        withBrowser(mediaBrowserListenableFuture) { browser ->
            if (browser.mediaItemCount >= 1) return@withBrowser
            // The service restores this same queue and waits for the pings first, and reaching a
            // browser means that restore is already in flight.
            if (ConnectionUtil.pingsOutstanding()) return@withBrowser
            // Sin contar antes las filas (bloqueaba el hilo principal): init no hace nada si la
            // cola guardada está vacía.
            init(browser)
        }
    }

    // Restaura la cola guardada, ya ordenada y con sus partes.
    private fun init(browser: MediaBrowser) {
        backgroundExecutor.execute {
            val items = QueueSections.mapStoredRows(queueRepository().getQueueRows())
            if (items.isEmpty()) return@execute
            val lastPlayed = queueRepository().getLastPlayedMedia()
            val found = if (lastPlayed != null) MappingUtil.indexOfMediaId(items, lastPlayed.id) else -1
            val index = if (found >= 0) found else 0
            val position = if (found >= 0 && lastPlayed != null) resumePosition(lastPlayed) else 0L

            mainHandler.post {
                // The user can start something while we map, and check() only tested this before
                // the mapping began. Do not stomp their pick.
                if (browser.mediaItemCount > 0) return@post
                browser.setMediaItems(items, index, position)
                browser.prepare()
            }
        }
    }

    @JvmStatic
    fun startQueue(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?, media: List<Child>?, startIndex: Int) {
        startQueue(mediaBrowserListenableFuture, media, startIndex, 0L, null)
    }

    /** Como startQueue, con el nombre del origen para la pantalla de cola ("Siguiente de: …"). */
    @JvmStatic
    fun startQueue(
        mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?,
        media: List<Child>?,
        startIndex: Int,
        contextTitle: String?,
    ) {
        startQueue(mediaBrowserListenableFuture, media, startIndex, 0L, contextTitle)
    }

    @JvmStatic
    fun startQueue(
        mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?,
        media: List<Child>?,
        startIndex: Int,
        startPositionMs: Long,
    ) {
        startQueue(mediaBrowserListenableFuture, media, startIndex, startPositionMs, null)
    }

    /**
     * Empieza un origen nuevo (álbum, playlist, lista...). El servicio lo coloca en onSetMediaItems
     * conservando lo añadido a mano y el modo aleatorio (QueueOps), y escribe la copia en la base de
     * datos.
     */
    @JvmStatic
    fun startQueue(
        mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?,
        media: List<Child>?,
        startIndex: Int,
        startPositionMs: Long,
        contextTitle: String?,
    ) {
        startQueueWithSeed(mediaBrowserListenableFuture, media, startIndex, startPositionMs, contextTitle, null)
    }

    @JvmStatic
    fun startQueue(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?, media: Child?) {
        if (media == null) return
        startQueue(mediaBrowserListenableFuture, listOf(media), 0, 0L)
    }

    /**
     * Radio de música parecida (SimilarRadio) desde una canción, un álbum o un artista. Desde una
     * canción, [seedSong] suena primero. Si no hay nada que reproducir se llama a [onEmpty] o, si es
     * null, se avisa de que el servidor no ha devuelto nada.
     */
    @JvmStatic
    fun startSimilarRadio(
        mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?,
        seed: SimilarRadio.Seed?,
        seedSong: Child?,
        onEmpty: Runnable?,
    ) {
        if (mediaBrowserListenableFuture == null || seed == null) return
        SimilarRadio.first(seed, seedSong, emptySet()) { songs ->
            val playable = ArrayList(songs)
            MusicUtil.ratingFilter(playable)
            val name = (if (seed.type == Constants.SeedType.ARTIST) SimilarRadio.artistName(seed, songs) else seed.title) ?: ""
            if (playable.isEmpty()) {
                if (onEmpty != null) {
                    onEmpty.run()
                } else {
                    Toast.makeText(App.getContext(), App.getContext().getString(R.string.radio_empty, name), Toast.LENGTH_LONG).show()
                }
                return@first
            }
            val title = App.getContext().getString(R.string.radio_title, name)
            startQueueWithSeed(mediaBrowserListenableFuture, playable, 0, 0L, title, seed.encode())
        }
    }

    private fun startQueueWithSeed(
        mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?,
        media: List<Child>?,
        startIndex: Int,
        startPositionMs: Long,
        contextTitle: String?,
        radioSeed: String?,
    ) {
        if (mediaBrowserListenableFuture == null || media.isNullOrEmpty()) return
        withBrowser(mediaBrowserListenableFuture) { browser ->
            // Map off the caller thread: getUri does a blocking DB lookup per song.
            backgroundExecutor.execute {
                val items = ArrayList(MappingUtil.mapMediaItems(media))
                if (items.isEmpty()) return@execute
                if (contextTitle != null) items[0] = QueueSections.withContextTitle(items[0], contextTitle)
                if (radioSeed != null) items[0] = QueueSections.withRadioSeed(items[0], radioSeed)
                val start = startIndex.coerceIn(0, items.size - 1)
                mainHandler.post {
                    browser.setMediaItems(items, start, startPositionMs)
                    browser.prepare()
                    browser.play()
                }
            }
        }
    }

    /** Las radios ocupan la lista entera; el servicio guarda la cola de canciones (RadioQueueHolder). */
    @JvmStatic
    fun startRadio(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?, internetRadioStation: InternetRadioStation?) {
        if (mediaBrowserListenableFuture == null || internetRadioStation == null) return
        withBrowser(mediaBrowserListenableFuture) { browser ->
            browser.setMediaItem(MappingUtil.mapInternetRadioStation(internetRadioStation))
            browser.prepare()
            browser.play()
        }
    }

    /** Vuelve a la cola de canciones que había antes de la radio; con index, desde esa canción. */
    @JvmStatic
    fun resumeSongQueue(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?, index: Int) {
        val args = Bundle()
        args.putInt(Constants.QUEUE_ARG_INDEX, index)
        sendQueueCommand(mediaBrowserListenableFuture, Constants.CUSTOM_COMMAND_RESUME_SONG_QUEUE, args)
    }

    /**
     * Añade a mano: playImmediatelyAfter = "Reproducir a continuación" (justo detrás de lo que
     * suena); si no, "Añadir a la cola" (detrás de lo añadido a mano, antes del resto del origen).
     */
    @JvmStatic
    fun enqueue(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?, media: List<Child>?, playImmediatelyAfter: Boolean) {
        if (mediaBrowserListenableFuture == null || media.isNullOrEmpty()) return
        withBrowser(mediaBrowserListenableFuture) { browser ->
            backgroundExecutor.execute {
                val items = MappingUtil.mapMediaItems(media)
                mainHandler.post {
                    if (playImmediatelyAfter) QueueOps.playNext(browser, items) else QueueOps.addToQueue(browser, items)
                }
            }
        }
    }

    @JvmStatic
    fun enqueue(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?, media: Child?, playImmediatelyAfter: Boolean) {
        if (media == null) return
        enqueue(mediaBrowserListenableFuture, listOf(media), playImmediatelyAfter)
    }

    /** Amplía el origen desde el servicio (mezclas, reproducción continua); [onDone] en el hilo principal. */
    @OptIn(markerClass = [UnstableApi::class])
    private fun appendContext(queueTarget: QueueTarget, media: List<Child>, onDone: Runnable?) {
        mapInBackground(media) { items ->
            val player = queueTarget.livePlayer()
            if (player == null) {
                Log.d(TAG, "appendContext: queue target gone, dropping ${items.size} items")
            } else {
                QueueOps.insertContext(player, items)
            }
            onDone?.run()
        }
    }

    /**
     * Mapea fuera del hilo principal (getUri consulta la base de datos por canción) y entrega el
     * resultado en el hilo principal, donde se toca el reproductor.
     */
    @JvmStatic
    fun mapInBackground(media: List<Child>, onMapped: (List<MediaItem>) -> Unit) {
        val copy = ArrayList(media)
        backgroundExecutor.execute {
            val items = MappingUtil.mapMediaItems(copy)
            mainHandler.post { onMapped(items) }
        }
    }

    /** Radio de música parecida desde lo que suena (lo hace el servicio, igual que desde la notificación). */
    @JvmStatic
    fun instantMixFromCurrent(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?) {
        sendQueueCommand(mediaBrowserListenableFuture, Constants.CUSTOM_COMMAND_INSTANT_MIX_ON, Bundle.EMPTY)
    }

    /** Baraja una vez lo pendiente del origen, sin tocar lo añadido a mano. */
    @JvmStatic
    fun shuffleUpcoming(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?) {
        sendQueueCommand(mediaBrowserListenableFuture, Constants.CUSTOM_COMMAND_QUEUE_SHUFFLE_UPCOMING, Bundle.EMPTY)
    }

    /** Mueve un elemento; el servicio le asigna la parte que corresponde al sitio donde cae. */
    @JvmStatic
    fun move(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?, from: Int, to: Int) {
        val args = Bundle()
        args.putInt(Constants.QUEUE_ARG_FROM, from)
        args.putInt(Constants.QUEUE_ARG_TO, to)
        sendQueueCommand(mediaBrowserListenableFuture, Constants.CUSTOM_COMMAND_QUEUE_MOVE, args)
    }

    @JvmStatic
    fun remove(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?, toRemove: Int) {
        withBrowser(mediaBrowserListenableFuture) { browser -> QueueOps.remove(browser, toRemove) }
    }

    @JvmStatic
    fun removeRange(mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>?, fromItem: Int, toItem: Int) {
        withBrowser(mediaBrowserListenableFuture) { browser -> removeRange(browser, fromItem, toItem) }
    }

    @JvmStatic
    fun removeRange(queueTarget: QueueTarget, fromItem: Int, toItem: Int) {
        val player = queueTarget.livePlayer()
        if (player == null) {
            Log.d(TAG, "removeRange: queue target gone")
            return
        }
        removeRange(player, fromItem, toItem)
    }

    private fun removeRange(player: Player, fromItem: Int, toItem: Int) {
        val from = maxOf(0, fromItem)
        val to = minOf(player.mediaItemCount, toItem)
        if (from < to) player.removeMediaItems(from, to)
    }

    private fun withBrowser(future: ListenableFuture<MediaBrowser>?, action: (MediaBrowser) -> Unit) {
        if (future == null) return
        future.addListener({
            try {
                if (future.isDone) action(future.get())
            } catch (e: ExecutionException) {
                Log.e(TAG, "MediaBrowser unavailable", e)
            } catch (e: InterruptedException) {
                Log.e(TAG, "MediaBrowser unavailable", e)
            }
        }, MoreExecutors.directExecutor())
    }

    private fun sendQueueCommand(future: ListenableFuture<MediaBrowser>?, action: String, args: Bundle) {
        withBrowser(future) { browser ->
            val result = browser.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args)
            Futures.addCallback(result, object : FutureCallback<SessionResult> {
                override fun onSuccess(sessionResult: SessionResult) {
                    if (sessionResult.resultCode != SessionResult.RESULT_SUCCESS) {
                        Log.w(TAG, "$action rejected with code ${sessionResult.resultCode}")
                    }
                }

                override fun onFailure(t: Throwable) {
                    Log.e(TAG, "$action failed", t)
                }
            }, MoreExecutors.directExecutor())
        }
    }

    @JvmStatic
    fun setLastPlayedTimestamp(mediaItem: MediaItem?) {
        if (mediaItem != null) queueRepository().setLastPlayedTimestamp(mediaItem.mediaId)
    }

    @JvmStatic
    fun setResumePoint(mediaItem: MediaItem?, ms: Long) {
        if (mediaItem == null) return
        val metadata = mediaItem.mediaMetadata
        val extras = metadata.extras
        val type = extras?.getString("type")
        val durationMs = (extras?.getInt("duration") ?: 0) * 1000L

        // Radio is live - never write a position for it.
        if (Constants.MEDIA_TYPE_RADIO == type) return

        // Queue-row restore: the position that brings a song back where it stopped on the next
        // play-from-queue. Applies to every ordinary track, short or long.
        queueRepository().setResumePoint(mediaItem.mediaId, ms)

        if (ms <= 0) {
            // Posición 0 (p. ej. al terminar la cola): resumePosition lee primero el almacén local,
            // así que no debe quedar allí una posición anterior.
            Preferences.clearResumePoint(mediaItem.mediaId)
            return
        }

        // Long music tracks (>10 min) also keep their point in the local store (see resumePosition).
        // The point is re-persisted periodically during playback (see BaseMediaService) and cleared
        // when the track plays to completion.
        if (!isResumable(type, durationMs)) return

        Preferences.saveResumePoint(
            mediaItem.mediaId,
            ms,
            metadata.title?.toString(),
            metadata.albumTitle?.toString(),
            metadata.artist?.toString(),
            extras?.getString("albumId"),
            extras?.getString("coverArtId"),
            type,
        )
    }

    // Only long music tracks; radio is live.
    @JvmStatic
    @VisibleForTesting
    fun isResumable(type: String?, durationMs: Long): Boolean =
        Constants.MEDIA_TYPE_MUSIC == type && durationMs > 10L * 60L * 1000L

    /** Olvida la posición guardada de una canción escuchada entera. */
    @JvmStatic
    fun deleteResumePoint(mediaItem: MediaItem?) {
        if (mediaItem != null) Preferences.clearResumePoint(mediaItem.mediaId)
    }

    /**
     * Saved resume position for a song, falling back to the legacy queue-row position
     * (playing_changed) so an upgrade from a pre-resume-point build keeps its spot.
     */
    @JvmStatic
    fun resumePosition(lastPlayed: Queue): Long {
        val saved = Preferences.getResumePoint(lastPlayed.id)
        return if (saved != 0L) saved else maxOf(0L, lastPlayed.playingChanged)
    }

    @JvmStatic
    fun scrobble(mediaItem: MediaItem?, submission: Boolean) {
        val extras = mediaItem?.mediaMetadata?.extras ?: return
        if (Preferences.isScrobblingEnabled()) songRepository().scrobble(extras.getString("id"), submission)
    }

    // A play counts once it has passed half the track or 4 minutes, whichever comes first; never under 30 seconds.
    @JvmStatic
    fun meetsScrobbleThreshold(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 30_000L) return false
        return positionMs >= minOf(durationMs / 2, 240_000L)
    }

    @JvmStatic
    @OptIn(markerClass = [UnstableApi::class])
    fun continuousPlay(mediaItem: MediaItem, queueTarget: QueueTarget) {
        if (continuousPlayIsRunning.get() || !Preferences.isInstantMixUsable()) {
            Log.d(TAG, "Continuous Play: already running")
            return
        }
        val player = queueTarget.livePlayer()
        if (player == null) {
            Log.d(TAG, "Continuous Play: queue target gone")
            return
        }
        // Las radios por internet no se amplían, y la radio de música parecida se amplía sola
        // desde su semilla (BaseMediaService.maybeExtendSimilarRadio).
        if (QueueSections.isRadio(mediaItem) || Preferences.getSimilarRadioSeed() != null) return
        Log.d(TAG, "Continuous Play")

        Preferences.setLastInstantMix()
        continuousPlayIsRunning.set(true)

        // Keep only NUMBER_TRACKS_KEEP_IN_QUEUE items in queue before starting continuous play.
        val currentIndex = if (player.currentMediaItem != null) player.currentMediaItemIndex else 0
        val firstToKeep = maxOf(0, currentIndex - Preferences.getNumberOfTracksKeepInQueue())
        if (firstToKeep > 0) {
            Log.d(TAG, "Continuous Play: purging $firstToKeep old items from queue")
            removeRange(queueTarget, 0, firstToKeep)
        }
        val artistId = mediaItem.mediaMetadata.extras?.getString("artistId")

        // La misma radio por artistas similares, desde la última canción de la cola.
        val seed = SimilarRadio.Seed.of(Constants.SeedType.TRACK, mediaItem.mediaId, artistId, null)
        if (seed == null) {
            continuousPlayIsRunning.set(false)
            return
        }
        SimilarRadio.next(seed, queuedIds(player), artistId) { media ->
            // Lo que ya está en la cola puede haber cambiado mientras llegaba la tanda.
            val live = queueTarget.livePlayer()
            val filtered = if (live == null) media else {
                val current = queuedIds(live)
                media.filter { it.id !in current }
            }
            if (filtered.isNotEmpty()) {
                Log.d(TAG, "Continuous Play: adding ${filtered.size} similar tracks")
                // Sigue en marcha hasta que se añaden (el mapeo va en segundo plano).
                appendContext(queueTarget, filtered) { continuousPlayIsRunning.set(false) }
                return@next
            }
            Log.w(TAG, "Continuous Play: no new similar tracks")
            continuousPlayIsRunning.set(false)
        }
    }

    private fun queuedIds(player: Player): Set<String> =
        (0 until player.mediaItemCount).mapTo(HashSet()) { player.getMediaItemAt(it).mediaId }

    @JvmStatic
    fun saveChronology(mediaItem: MediaItem?) {
        if (mediaItem != null) ChronologyRepository().insert(Chronology(mediaItem))
    }

    @JvmStatic
    fun clearDatabase() {
        queueRepository().deleteAll()
    }

    private fun queueRepository() = QueueRepository()

    private fun songRepository() = SongRepository()
}
