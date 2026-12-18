package io.github.jimenezgarciaca.nav4android.ui.queue

import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.service.QueueSections
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaylistChooserDialog
import io.github.jimenezgarciaca.nav4android.ui.fragment.PlayerBottomSheetFragment
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioReader
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioWriter
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaybackViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.PlayerBottomSheetViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerQueueBridge @JvmOverloads constructor(
    private val composeView: ComposeView,
    private val fragment: PlayerBottomSheetFragment,
    private val playerBottomSheetViewModel: PlayerBottomSheetViewModel,
    private val playbackViewModel: PlaybackViewModel,
    private val downloadRepository: DownloadRepository = DownloadRepository()
) {
    var isQueueOpen by mutableStateOf(false)
        private set

    private var backCallback: OnBackPressedCallback? = null
    private var sheetHide: (suspend () -> Unit)? = null

    fun init() {
        composeView.visibility = View.GONE
        backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                closeQueue()
            }
        }
        fragment.requireActivity().onBackPressedDispatcher.addCallback(
            fragment.viewLifecycleOwner,
            backCallback!!
        )

        composeView.apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val rawQueueState by playerBottomSheetViewModel.queueSong.observeAsState(
                    playerBottomSheetViewModel.queueSong.value ?: emptyList()
                )
                val rawChildList = remember(rawQueueState) {
                    rawQueueState.map { it as Child }
                }
                var queueState by remember { mutableStateOf(rawChildList) }
                LaunchedEffect(rawChildList) {
                    val oldIds = queueState.map { it.id }
                    val newIds = rawChildList.map { it.id }
                    if (oldIds != newIds) {
                        queueState = rawChildList
                    }
                }

                val currentItemIndexState by playbackViewModel.currentMediaItemIndex.observeAsState(
                    playbackViewModel.currentMediaItemIndex.value ?: -1
                )
                val currentSongIdState by playbackViewModel.currentSongId.observeAsState(
                    playbackViewModel.currentSongId.value
                )
                val isPlayingState by playbackViewModel.isPlaying.observeAsState(
                    playbackViewModel.isPlaying.value ?: false
                )
                val isRadioState by playbackViewModel.isRadio.observeAsState(
                    playbackViewModel.isRadio.value ?: false
                )
                // Se lee al cambiar la cola: el servicio lo guarda antes de colocar un origen nuevo.
                val contextTitle = remember(rawQueueState) { Preferences.getQueueContextTitle() }

                val liveDownloads by downloadRepository.getLiveDownload().observeAsState(emptyList())
                val downloadedIds = remember(liveDownloads) {
                    liveDownloads?.mapNotNull { it.id }?.toSet() ?: emptySet()
                }
                val externalRefresh by ExternalAudioReader.getRefreshEvents().observeAsState()
                val scope = rememberCoroutineScope()
                val latestRaw by rememberUpdatedState(rawChildList)

                // Reads the player, not the UI mirror: positions for edits must
                // come from the browser (or the remote session), never from a
                // potentially stale displayed index.
                fun browserSnapshot() = try {
                    fragment.mediaBrowserListenableFuture
                        ?.takeIf { it.isDone }?.get()
                } catch (_: Exception) {
                    null
                }

                // Optimistic edits assume the backend applies them. If no
                // confirming emission arrives, fall back to last known-good
                // instead of stranding a divergent list.
                fun watchConvergence(preIds: List<String>) {
                    val pre = preIds.toList()
                    scope.launch {
                        delay(2000)
                        if (latestRaw.map { it.id } == pre) {
                            queueState = latestRaw
                        }
                    }
                }

                val currentRawSongs = queueState

                val currentIndex = remember(currentRawSongs, currentItemIndexState, currentSongIdState) {
                    val playerIdx = currentItemIndexState ?: -1
                    if (playerIdx in currentRawSongs.indices &&
                        (currentSongIdState == null || currentRawSongs[playerIdx].id == currentSongIdState)
                    ) {
                        playerIdx
                    } else if (currentSongIdState != null) {
                        val idx = currentRawSongs.indexOfFirst { it.id == currentSongIdState }
                        if (idx >= 0) idx else -1
                    } else {
                        -1
                    }
                }
                val effectiveIsPlaying = isPlayingState ?: false

                PlayerQueueSheet(
                    isOpen = isQueueOpen,
                    onDismissRequest = { closeQueue() },
                    queueSongs = currentRawSongs,
                    currentIndex = currentIndex,
                    currentSongId = currentSongIdState,
                    isPlaying = effectiveIsPlaying,
                    downloadedIds = downloadedIds,
                    externalRefreshTrigger = externalRefresh,
                    onTrackClick = { clickedIndex, clickedSong, currentSnapshot ->
                        val browserFuture = fragment.mediaBrowserListenableFuture ?: return@PlayerQueueSheet
                        browserFuture.addListener({
                            try {
                                val mediaBrowser = browserFuture.get()
                                val currentIdx = mediaBrowser.currentMediaItemIndex
                                val currentItem = mediaBrowser.currentMediaItem
                                if (QueueSections.isRadio(currentItem)) {
                                    // Suena una radio: la lista es la cola de canciones guardada.
                                    MediaManager.resumeSongQueue(browserFuture, clickedIndex)
                                } else if (currentIdx == clickedIndex && currentItem != null && currentItem.mediaId == clickedSong.id) {
                                    if (mediaBrowser.isPlaying) {
                                        mediaBrowser.pause()
                                    } else {
                                        mediaBrowser.play()
                                    }
                                } else {
                                    // La lista en pantalla puede ir un instante por detrás del
                                    // reproductor: se busca la canción por id cerca del índice pulsado
                                    // en lugar de volver a cargar la cola (duplicaría lo añadido a mano).
                                    val count = mediaBrowser.mediaItemCount
                                    val target = if (clickedIndex in 0 until count &&
                                        mediaBrowser.getMediaItemAt(clickedIndex).mediaId == clickedSong.id
                                    ) {
                                        clickedIndex
                                    } else {
                                        (0 until count)
                                            .filter { mediaBrowser.getMediaItemAt(it).mediaId == clickedSong.id }
                                            .minByOrNull { kotlin.math.abs(it - clickedIndex) } ?: -1
                                    }
                                    if (target >= 0) {
                                        mediaBrowser.seekTo(target, 0)
                                        mediaBrowser.play()
                                    } else if (count == 0) {
                                        MediaManager.startQueue(browserFuture, currentSnapshot, clickedIndex)
                                    }
                                }
                            } catch (e: Exception) {
                                Log.e("PlayerQueueBridge", "Error triggering playback", e)
                            }
                        }, ContextCompat.getMainExecutor(context))
                    },
                    onRemoveTrack = { removeIndex ->
                        run {
                            val browser = browserSnapshot()
                            val realIndex = browser?.currentMediaItemIndex
                            val count = browser?.mediaItemCount ?: currentRawSongs.size
                            if (realIndex != null && removeIndex != realIndex && count > 1 &&
                                removeIndex in currentRawSongs.indices
                            ) {
                                watchConvergence(latestRaw.map { it.id })
                                queueState = queueState.toMutableList().also { it.removeAt(removeIndex) }
                            }
                            MediaManager.remove(fragment.mediaBrowserListenableFuture, removeIndex)
                        }
                    },
                    onSwapTracks = { from, to ->
                        run {
                            val reordered = queueState.toMutableList()
                            if (from in reordered.indices && to in reordered.indices) {
                                watchConvergence(latestRaw.map { it.id })
                                val item = reordered.removeAt(from)
                                reordered.add(to, item)
                                queueState = reordered
                                MediaManager.move(fragment.mediaBrowserListenableFuture, from, to)
                            }
                        }
                    },
                    onClearUpcoming = { songs, curIdx ->
                        val browserFuture = fragment.mediaBrowserListenableFuture ?: return@PlayerQueueSheet
                        val startPos = (browserSnapshot()?.currentMediaItemIndex ?: curIdx) + 1
                        val endPos = songs.size
                        if (startPos in 1..endPos) {
                            watchConvergence(latestRaw.map { it.id })
                            queueState = queueState.take(startPos)
                            MediaManager.removeRange(browserFuture, startPos, endPos)
                        }
                    },
                    onShuffleUpcoming = { _, _ ->
                        // Lo hace el servicio, que deja intacto lo añadido a mano.
                        MediaManager.shuffleUpcoming(fragment.mediaBrowserListenableFuture)
                    },
                    onSaveToPlaylist = ::saveToPlaylist,
                    onDownloadAll = ::downloadAll,
                    onSheetReady = { sheetHide = it },
                    isRadioPlaying = isRadioState ?: false,
                    contextTitle = contextTitle,
                    onResumeSongQueue = {
                        MediaManager.resumeSongQueue(fragment.mediaBrowserListenableFuture, -1)
                    }
                )
            }
        }
    }

    fun openQueue() {
        if (isQueueOpen) return
        composeView.visibility = View.VISIBLE
        isQueueOpen = true
        backCallback?.isEnabled = true
        fragment.updateBottomSheetDraggableState()
    }

    fun closeQueue() {
        if (!isQueueOpen) return
        val hide = sheetHide
        val canAnimate = hide != null &&
            fragment.viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        if (!canAnimate) {
            closeImmediate()
            return
        }
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            try {
                hide()
            } catch (_: Exception) {
            } finally {
                closeImmediate()
            }
        }
    }

    private fun closeImmediate() {
        if (!isQueueOpen) return
        isQueueOpen = false
        composeView.visibility = View.GONE
        backCallback?.isEnabled = false
        fragment.updateBottomSheetDraggableState()
    }

    private fun saveToPlaylist(songs: List<Child>) {
        val context = fragment.context ?: return
        if (songs.isEmpty()) {
            Toast.makeText(context, R.string.player_queue_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val bundle = Bundle().apply {
            putParcelableArrayList(Constants.TRACKS_OBJECT, ArrayList(songs))
        }
        PlaylistChooserDialog().apply {
            arguments = bundle
        }.show(fragment.parentFragmentManager, null)
    }

    private fun downloadAll(songs: List<Child>) {
        val context = fragment.context ?: return
        if (songs.isEmpty()) {
            Toast.makeText(context, R.string.player_queue_empty, Toast.LENGTH_SHORT).show()
            return
        }
        fragment.viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            var count = 0
            if (Preferences.getDownloadDirectoryUri() == null) {
                val dm = DownloadUtil.getDownloadTracker(context)
                if (dm != null) {
                    val validItems = mutableListOf<androidx.media3.common.MediaItem>()
                    val validModels = mutableListOf<Download>()
                    for (song in songs) {
                        try {
                            // mapDownload y no mapMediaItem: este último da la URL de streaming
                            // (transcodificada), no la de descarga.
                            val item = MappingUtil.mapDownload(song)
                            if (item != null) {
                                validItems.add(item)
                                validModels.add(Download(song).apply {
                                    artist = song.artist
                                    album = song.album
                                    coverArtId = song.coverArtId
                                })
                            }
                        } catch (e: Exception) {
                            Log.e("PlayerQueueBridge", "Skipping unmappable song in downloadAll: ${song.id}", e)
                        }
                    }
                    if (validItems.isNotEmpty()) {
                        withContext(Dispatchers.Main) {
                            dm.download(validItems, validModels)
                        }
                        count = validItems.size
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        val currentContext = fragment.context ?: return@withContext
                        Toast.makeText(currentContext, R.string.notification_download_failed, Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
            } else {
                for (song in songs) {
                    if (ExternalAudioReader.getUri(song) == null) {
                        ExternalAudioWriter.downloadToUserDirectory(context, song)
                        count++
                    }
                }
            }
            withContext(Dispatchers.Main) {
                val currentContext = fragment.context ?: return@withContext
                val msg = if (count > 0) {
                    currentContext.resources.getQuantityString(R.plurals.songs_download_started, count, count)
                } else {
                    currentContext.getString(R.string.player_queue_all_downloaded)
                }
                Toast.makeText(currentContext, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
