package com.eddyizm.tempus.service

import com.eddyizm.tempus.util.StartupTrace
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.eddyizm.tempus.R
import com.eddyizm.tempus.repository.AutomotiveRepository
import com.eddyizm.tempus.repository.SimilarRadio
import com.eddyizm.tempus.util.Constants
import com.eddyizm.tempus.util.ConstantsAA
import com.eddyizm.tempus.util.MappingUtil
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

private const val TAG = "MediaLibrarySessionCallback"
private val queueSourceCache = ConcurrentHashMap<String, List<MediaItem>>()

// Hilo para resolver la cola de Android Auto sin bloquear el hilo principal.
private val queueExecutor = Executors.newSingleThreadExecutor()

@UnstableApi
class MediaLibrarySessionCallback(
    context: Context,
    service: BaseMediaService,
    private val automotiveRepository: AutomotiveRepository
) : BaseSessionCallback(context, service) {
    init {
        MediaBrowserTree.initialize(context, automotiveRepository)
    }

    // ─────────────────────────────────────────────────────────────
    // Android Auto — browse
    // ─────────────────────────────────────────────────────────────

    override fun onGetLibraryRoot(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<MediaItem>> {
        Log.d(TAG, "onGetLibraryRoot Start pkg=${browser.packageName}")
        StartupTrace.mark("onGetLibraryRoot ${browser.packageName}")
        MediaBrowserTree.buildTree()
        return Futures.immediateFuture(LibraryResult.ofItem(MediaBrowserTree.getRootItem(), params))
    }

    override fun onGetChildren(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        val future = MediaBrowserTree.getChildren(parentId)

        Log.d(TAG, "onGetChildren parentId = $parentId")

        return Futures.transform(future, { result ->
            val items = result.value ?: emptyList()
            queueSourceCache[ConstantsAA.QUEUE_CACHED_SOURCE] = items
            result
        }, MoreExecutors.directExecutor())
    }

    // ─────────────────────────────────────────────────────────────
    // Android Auto — queue resolution
    // ─────────────────────────────────────────────────────────────

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        Log.d(TAG, "onSetMediaItems")
        val firstItem = mediaItems.firstOrNull()
            ?: return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)

        Log.d(TAG, "mediaId = ${firstItem.mediaId}, startIndex = $startIndex, startPositionMs = $startPositionMs")

        // La radio ocupa la lista entera; el servicio guarda la cola de canciones (RadioQueueHolder)
        // y la tabla de la cola no se toca.
        if (isRadio(firstItem)) {
            return super.onSetMediaItems(mediaSession, controller, mediaItems, 0, 0)
        }

        // Restauraciones: la lista ya viene ordenada y con sus partes.
        if (QueueOps.isArranged(mediaItems)) {
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex, startPositionMs)
            )
        }

        val futureQueue = resolveQueueForItem(firstItem, mediaItems)

        return Futures.transform(
            futureQueue,
            { resolvedItems ->
                val resolved = resolvedItems ?: emptyList()
                if (resolved.isEmpty()) {
                    return@transform MediaSession.MediaItemsWithStartPosition(resolved, startIndex, startPositionMs)
                }
                // La aplicación manda la lista entera y el índice elegido; Android Auto manda solo
                // el elemento pulsado y aquí se recupera la lista de la que forma parte.
                val start = if (mediaItems.size > 1) {
                    startIndex.coerceIn(0, resolved.size - 1)
                } else {
                    resolved.indexOfFirst { it.mediaId == firstItem.mediaId }.coerceAtLeast(0)
                }
                val (arranged, arrangedStart) =
                    QueueOps.arrangeNewContext(mediaSession.player, resolved, start)
                MediaSession.MediaItemsWithStartPosition(arranged, arrangedStart, startPositionMs)
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        Log.d(TAG, "onAddMediaItems")
        val firstItem = mediaItems.firstOrNull() ?: return Futures.immediateFuture(mediaItems)

        Log.d(TAG, "mediaId = ${firstItem.mediaId}")
        val extras = firstItem.requestMetadata.extras ?: firstItem.mediaMetadata.extras
        Log.d(TAG, "extras: ${extras?.keySet()?.joinToString { key -> "$key=${extras.getString(key)}" } ?: "null"}")

        if (isRadio(firstItem)) {
            Log.d(TAG, "Radio")
            return fetchRadioItem(firstItem)
        }

        return Futures.transform(
            resolveQueueForItem(firstItem, mediaItems),
            { resolvedItems -> tagStartIndex(firstItem, resolvedItems) },
            MoreExecutors.directExecutor()
        )
    }

    // Android Auto puede pedir por esta vía la lista de la que forma parte el elemento pulsado.
    // Como aquí no se puede devolver el índice de inicio, se marca en el primer elemento y el
    // servicio salta a él en la primera transición (Constants.AA_START_INDEX).
    private fun tagStartIndex(firstItem: MediaItem, resolvedItems: List<MediaItem>): List<MediaItem> {
        if (resolvedItems.isEmpty()) return resolvedItems
        val startIndex = resolvedItems.indexOfFirst { it.mediaId == firstItem.mediaId }
        Log.d(TAG, "Start index for clicked item ${firstItem.mediaId} = $startIndex")
        if (startIndex <= 0) return resolvedItems

        val firstResolved = resolvedItems[0]
        val extras = Bundle(firstResolved.mediaMetadata.extras ?: Bundle()).apply {
            putInt(Constants.AA_START_INDEX, startIndex)
        }
        val newFirstResolved = firstResolved.buildUpon()
            .setMediaMetadata(firstResolved.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()

        val updatedResolved = resolvedItems.toMutableList()
        updatedResolved[0] = newFirstResolved
        return updatedResolved
    }

    private fun isRadio(item: MediaItem): Boolean {
        return item.mediaId.startsWith("ir-") ||
                item.mediaMetadata.extras?.getString("type", "") == Constants.MEDIA_TYPE_RADIO ||
                item.requestMetadata.extras?.getString("type", "") == Constants.MEDIA_TYPE_RADIO
    }

    private fun fetchRadioItem(firstItem: MediaItem): ListenableFuture<List<MediaItem>> {
        val radioFuture = Futures.transformAsync(
            automotiveRepository.internetRadioStations,
            { result ->
                val selected = result?.value?.find { it.mediaId == firstItem.mediaId }
                if (selected != null) {
                    val updated = selected.buildUpon()
                        .setMimeType(selected.localConfiguration?.mimeType)
                        .build()
                    Futures.immediateFuture(listOf(updated))
                } else {
                    Futures.immediateFuture(listOf(firstItem))
                }
            },
            androidx.core.content.ContextCompat.getMainExecutor(context)
        )
        return Futures.catchingAsync(
            radioFuture,
            Exception::class.java,
            { Futures.immediateFuture(listOf(firstItem)) },
            androidx.core.content.ContextCompat.getMainExecutor(context)
        )
    }

    private fun resolveQueueForItem(
        firstItem: MediaItem,
        mediaItems: List<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        Log.d(TAG, "Resolve queue for item")

        val extras = firstItem.requestMetadata.extras ?: firstItem.mediaMetadata.extras
        val parentId = extras?.getString("parent_id")

        val futureQueue: ListenableFuture<List<MediaItem>> = when {
            parentId?.startsWith(ConstantsAA.QUEUE_CACHED_SOURCE) == true -> {
                Log.d(TAG, "Fetching AA list source tracks for $parentId")
                val cachedItems = queueSourceCache[ConstantsAA.QUEUE_CACHED_SOURCE] ?: emptyList()
                Futures.immediateFuture(cachedItems)
            }

            firstItem.mediaId.startsWith(ConstantsAA.INSTANTMIX_SOURCE) -> {
                Log.d(TAG, "Similar radio for ${firstItem.mediaId}")

                // La mezcla de artista de Android Auto es la misma radio de música parecida que
                // la de la aplicación: se amplía sola desde el artista (BaseMediaService).
                val artistId = firstItem.mediaId.removePrefix(ConstantsAA.INSTANTMIX_SOURCE).substringAfter("]")
                val seed = SimilarRadio.Seed(
                    Constants.SeedType.ARTIST, artistId, artistId, firstItem.mediaMetadata.title?.toString()
                )
                val future = SettableFuture.create<List<MediaItem>>()
                SimilarRadio.first(seed, null, emptySet()) { songs ->
                    queueExecutor.execute {
                        try {
                            automotiveRepository.setChildrenMetadata(songs)
                            val items = MappingUtil.mapMediaItems(songs).toMutableList()
                            if (items.isNotEmpty()) {
                                val title = context.getString(R.string.similar_radio_title, seed.title ?: "")
                                items[0] = QueueSections.withRadioSeed(
                                    QueueSections.withContextTitle(items[0], title), seed.encode()
                                )
                            }
                            future.set(items)
                        } catch (e: Exception) {
                            future.setException(e)
                        }
                    }
                }
                future
            }

            firstItem.mediaId.startsWith(ConstantsAA.MADE_FOR_YOU_SOURCE) -> {
                Log.d(TAG, "Fetching MadeForYou for $firstItem.mediaId")

                val withoutPrefix = firstItem.mediaId.removePrefix(ConstantsAA.MADE_FOR_YOU_SOURCE)
                val countStr = withoutPrefix.substringAfter("[").substringBefore("]")
                val mixType = withoutPrefix.substringAfter("]")
                val count = countStr.toIntOrNull() ?: ConstantsAA.NUMBER_OF_TRACKS_IN_SMALL_MIX

                // connect handle
                MediaServiceExtensionRegistry.handler = TracksChangedExtension(automotiveRepository)

                Futures.transform(
                    automotiveRepository.getMadeForYou(mixType, count),
                    { it.value ?: emptyList() },
                    MoreExecutors.directExecutor()
                )
            }

            else -> {
                Log.d(TAG, "Fallback queue for item ${firstItem.mediaId}")
                // Las consultas a la base de datos se hacen fuera del hilo principal: Media3
                // llama a este callback desde el hilo de la aplicación.
                Futures.submit(Callable<List<MediaItem>> {
                    val resolvedItems = ArrayList<MediaItem>()
                    mediaItems.forEach { item ->
                        val sessionItem = item.localConfiguration?.uri?.let { item }
                            ?: automotiveRepository.getSessionMediaItem(item.mediaId)?.let { session ->
                                session.timestamp?.let { automotiveRepository.getMetadatas(it) }
                            }
                        sessionItem?.let { resolved ->
                            when (resolved) {
                                is List<*> -> resolvedItems.addAll(resolved.filterIsInstance<MediaItem>())
                                is MediaItem -> resolvedItems.add(resolved)
                                else -> { /* ignore */ }
                            }
                        }
                    }
                    if (resolvedItems.isEmpty()) resolvedItems.add(firstItem)
                    resolvedItems
                }, queueExecutor)
            }
        }

        return futureQueue
    }

    // ─────────────────────────────────────────────────────────────
    // Android Auto — search
    // ─────────────────────────────────────────────────────────────

    override fun onSearch(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<Void>> {
        session.notifySearchResultChanged(browser, query, 60, params)
        return Futures.immediateFuture(LibraryResult.ofVoid())
    }

    override fun onGetSearchResult(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        return MediaBrowserTree.search(query)
    }
}
