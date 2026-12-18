package io.github.jimenezgarciaca.nav4android.util

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.inspector.MetadataRetriever
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.model.ReplayGain
import io.github.jimenezgarciaca.nav4android.subsonic.models.ReplayGainInfo
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.log10

@OptIn(markerClass = [UnstableApi::class])
object ReplayGainUtil {
    private const val TAG = "ReplayGainUtil"
    private val tags = arrayOf(
        "REPLAYGAIN_TRACK_GAIN", "REPLAYGAIN_ALBUM_GAIN",
        "R128_TRACK_GAIN", "R128_ALBUM_GAIN",
        "REPLAYGAIN_TRACK_PEAK", "REPLAYGAIN_ALBUM_PEAK"
    )

    private val gainDataMap = ConcurrentHashMap<String, List<ReplayGain>>()

    private val prefetchedIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private const val PREFETCH_AHEAD = 3
    private val prefetchExecutor: ExecutorService = Executors.newFixedThreadPool(2)

    private val TAG_VALUE = Regex("""(-?\d+(?:\.\d+)?)\s*(?:dB)?\s*$""", RegexOption.IGNORE_CASE)

    // Audio processor that applies gain directly to PCM samples inside
    // ExoPlayer's audio pipeline.  Unlike player.setVolume() this is
    // sample-accurate across gapless transitions.
    private val audioProcessor = ReplayGainAudioProcessor()

    @Volatile
    private var playerRef: WeakReference<Player> = WeakReference(null)
    private val mainHandler = Handler(Looper.getMainLooper())

    @JvmStatic
    fun getAudioProcessor(): ReplayGainAudioProcessor = audioProcessor

    @JvmStatic
    fun release() {
        gainDataMap.clear()
        prefetchedIds.clear()
        playerRef = WeakReference(null)
    }

    @JvmStatic
    fun prefetchQueueGains(player: Player) {
        if (Preferences.getReplayGainMode() == "disabled") return

        playerRef = WeakReference(player)

        // Solo la actual y las próximas: antes se recorría la cola entera y, para cada pista sin
        // ganancia del servidor, MetadataRetriever abría su audio por la red. Con colas largas eran
        // cientos de descargas parciales. Se vuelve a llamar en cada cambio de pista.
        val count = player.mediaItemCount
        val from = maxOf(0, player.currentMediaItemIndex)
        val to = minOf(count, from + PREFETCH_AHEAD + 1)
        for (i in from until to) {
            val item = player.getMediaItemAt(i)

            if (item.localConfiguration == null) continue

            val mediaType = item.mediaMetadata.extras?.getString("type")
            if (Constants.MEDIA_TYPE_RADIO == mediaType) continue
            if (item.mediaId.startsWith("ir-")) continue

            // If the server-provided RG is already on the MediaItem, stash it
            // and skip the expensive MetadataRetriever network roundtrip.
            val serverInfo = extractServerInfo(item)
            if (serverInfo != null) {
                if (prefetchedIds.add(item.mediaId)) {
                    gainDataMap[item.mediaId] = serverInfoToGains(serverInfo)
                    Log.d(TAG, "Prefetch skip (server RG available) ${item.mediaId}")
                }
                continue
            }

            if (!prefetchedIds.add(item.mediaId)) continue

            submitPrefetch(item)
        }
    }

    private fun submitPrefetch(item: MediaItem) {
        prefetchExecutor.execute {
            try {
                MetadataRetriever.Builder(App.getInstance(), item).build().use { retriever ->
                    val trackGroups = retriever.retrieveTrackGroups().get(20, TimeUnit.SECONDS)

                    val metadataList = extractMetadata(trackGroups)
                    val gains = getReplayGains(metadataList)

                    // Only cache non-empty gains. If the server returned a
                    // transcoded stream that strips ReplayGain tags, gains will
                    // be all-zero. Storing empty gains poisons the cache: every
                    // subsequent lookup (reapplyCurrentTrackGain, applyGain, etc.)
                    // would find a non-null but useless entry and call
                    // setGainImmediate(preamp-only = -6 dB) onto a track that was
                    // already playing at the correct -18 dB, producing a spike.
                    // Only update the cache when we actually got usable data.
                    val prefetchedGainsValid = resolveTrackGain(gains) != 0f || resolveAlbumGain(gains) != 0f
                    if (prefetchedGainsValid) gainDataMap[item.mediaId] = gains
                    Log.d(TAG, "Prefetched ${item.mediaId} trackGain=${resolveTrackGain(gains)} valid=$prefetchedGainsValid")

                    // Post back to the main thread.  Two things can happen:
                    //  1. If the prefetched item is the CURRENT playing track
                    //     (prefetch finished AFTER the transition to it already
                    //     happened, which is common on first play with a cold
                    //     network), apply its gain immediately.  This corrects
                    //     the audio without waiting for onTracksChanged.
                    //  2. Queue the pending gain for the next gapless transition.
                    mainHandler.post {
                        val p = playerRef.get() ?: return@post

                        val current = p.currentMediaItem
                        if (current != null && item.mediaId == current.mediaId) {
                            val gain = resolveGain(p, gains)
                            // Only apply if we have real gain data. Empty prefetch
                            // gains (gain = 0f) must not call setGainImmediate —
                            // that would write preamp-only (-6 dB) into
                            // baselineGainLinear, poisoning every future seek
                            // restore (onFlush reads baselineGainLinear) and every
                            // reapplyCurrentTrackGain call, locking the volume at
                            // the wrong level for the rest of the track.
                            if (gain != 0f) {
                                val peak = resolvePeak(p, gains)
                                val totalGain = computeTotalGain(gain, peak)
                                Log.d(TAG, "Late prefetch for current track ${item.mediaId} — applying gain immediately totalGain=$totalGain")
                                audioProcessor.setGainImmediate(totalGain)
                            } else {
                                Log.d(TAG, "Late prefetch for current track ${item.mediaId} — empty gains, skipping setGainImmediate")
                            }
                        }

                        queuePendingForNextTrack(p)
                    }
                }
            } catch (e: Throwable) {
                Log.d(TAG, "Prefetch failed for ${item.mediaId}: $e")
                prefetchedIds.remove(item.mediaId)
            }
        }
    }

    @JvmStatic
    fun applyGain(player: Player, mediaItem: MediaItem?) {
        audioProcessor.clearPendingGain()

        if (mediaItem == null) {
            Log.d(TAG, "applyGain: null mediaItem or mediaId, skipping")
            return
        }

        // Fast path: OpenSubsonic RG data packed into the MediaItem extras.
        // This is always available synchronously for servers that return
        // replayGain on Child responses - no MetadataRetriever needed.
        val serverInfo = extractServerInfo(mediaItem)
        if (serverInfo != null) {
            val gains = serverInfoToGains(serverInfo)
            // Cache alongside any tag-extracted values so subsequent lookups
            // (queuePendingForNextTrack, etc.) don't re-parse the bundle.
            gainDataMap[mediaItem.mediaId] = gains
            prefetchedIds.add(mediaItem.mediaId)

            val gain = resolveGain(player, gains)
            val peak = resolvePeak(player, gains)
            val totalGain = computeTotalGain(gain, peak)
            Log.d(TAG, "applyGain: server RG for ${mediaItem.mediaId} gain=$gain peak=$peak totalGain=$totalGain")
            audioProcessor.setGainImmediate(totalGain)
            queuePendingForNextTrack(player)
            return
        }

        // Fallback path: values extracted from file tags via MetadataRetriever.
        val gains = gainDataMap[mediaItem.mediaId]
        if (gains != null) {
            val gain = resolveGain(player, gains)
            if (gain != 0f) {
                val peak = resolvePeak(player, gains)
                val totalGain = computeTotalGain(gain, peak)
                Log.d(TAG, "applyGain: tag cache hit for ${mediaItem.mediaId} gain=$gain peak=$peak totalGain=$totalGain")
                audioProcessor.setGainImmediate(totalGain)
            } else {
                // Cache entry exists but gain is zero: the track genuinely has
                // no ReplayGain data. Apply preamp-only so this track plays at the
                // correct reference level rather than inheriting the previous track's gain.
                val preampOnly = computeTotalGain(0f, 0f)
                Log.d(TAG, "applyGain: cache hit but gain=0 for ${mediaItem.mediaId}, applying preamp-only totalGain=$preampOnly")
                audioProcessor.setGainImmediate(preampOnly)
            }
        } else {
            Log.d(TAG, "applyGain: cache miss for ${mediaItem.mediaId}, holding current gain until onTracksChanged")
        }

        queuePendingForNextTrack(player)
    }

    @JvmStatic
    fun setReplayGain(player: Player, tracks: Tracks?) {
        if (tracks == null || tracks.groups.isEmpty()) return

        val currentItem = player.currentMediaItem

        // If the server already supplied RG for the current track, trust
        // that over tag-extracted values - the server's data is authoritative
        // (it reflects user-configured preamp, album grouping, etc.) and was
        // already applied synchronously in applyGain(). Avoid overwriting it
        // with tag-extracted values that may differ.
        if (currentItem != null && extractServerInfo(currentItem) != null) {
            Log.d(TAG, "setReplayGain: server RG already applied for ${currentItem.mediaId}, ignoring tag-extracted values")
            queuePendingForNextTrack(player)
            return
        }

        val metadataList = extractMetadata(tracks)
        var gains = getReplayGains(metadataList)

        // Guard against a known media3 behaviour: after a seek on a streaming
        // MP3 (or any format where ReplayGain tags live only in the file
        // header), ExoPlayer fires onTracksChanged with a Tracks object that
        // covers the new byte-range and therefore carries no ID3/Vorbis
        // metadata.  In that case getReplayGains() returns all-zero gains and
        // setGainImmediate(0 dB) would silently undo the correct gain that was
        // applied at track start.
        //
        // If the extracted gains are empty AND we already have a valid cached
        // result for this track, keep the cached value.  The cache is populated
        // on first play (via onTracksChanged with the full header data) and by
        // the MetadataRetriever prefetch path, so it is always authoritative
        // when present.
        val mediaId = currentItem?.mediaId
        val cached = mediaId?.let { gainDataMap[it] }
        val extractedIsEmpty = resolveTrackGain(gains) == 0f && resolveAlbumGain(gains) == 0f
        if (extractedIsEmpty && cached != null) {
            Log.d(TAG, "setReplayGain: extracted gains empty (seek past header?), keeping cached gains for $mediaId")
            gains = cached
        } else if (mediaId != null) {
            gainDataMap[mediaId] = gains
            prefetchedIds.add(mediaId)
        }

        val gain = resolveGain(player, gains)

        // Guard: if we have no effective gain data (all zeros), do NOT call
        // setGainImmediate. This mirrors reapplyCurrentTrackGain's behaviour:
        // "no data — leave the current gain unchanged."
        //
        // Without this guard, an onTracksChanged that fires with empty gains
        // (e.g. seeking past the ID3 header, or a transcoded stream with no
        // tags) and no cached data would call:
        //   setGainImmediate(computeTotalGain(0f, 0f)) = preamp = -6 dB
        // onto a track playing at e.g. -18 dB, causing a +12 dB spike.
        //
        // Tracks with a genuine 0 dB album/track gain are correctly handled
        // by applyGain() (called from onMediaItemTransition), which already
        // applied the correct preamp-only value when the track started.
        if (gain == 0f) {
            // No RG data for this track. Apply preamp-only so the track plays at
            // the correct reference level rather than inheriting whatever gain the
            // previous track left behind.
            val preampOnly = computeTotalGain(0f, 0f)
            Log.d(TAG, "setReplayGain: no effective gain data for $mediaId, applying preamp-only totalGain=$preampOnly")
            audioProcessor.setGainImmediate(preampOnly)
            queuePendingForNextTrack(player)
            return
        }

        val peak = resolvePeak(player, gains)
        audioProcessor.setGainImmediate(computeTotalGain(gain, peak))

        queuePendingForNextTrack(player)
    }

    /**
     * Re-asserts the correct gain for the track that is currently playing.
     *
     * Called from onPositionDiscontinuity whenever the user seeks within the same track. The
     * problem it solves: ExoPlayer's decoder can run ahead of the playhead, causing
     * onQueueEndOfStream() to fire before the seek is even issued. That leaves
     * endOfStreamPending = true in the audio processor. When the seek then triggers onFlush(),
     * the processor sees all three preconditions satisfied (hasPendingFlushGain &&
     * hasProcessedAnyInput && endOfStreamPending) and incorrectly promotes the next track's
     * pending gain onto the current track. If that pending gain is the fallback 0 dB value (no
     * RG data cached for the next track yet), the audio jumps to unity gain — the dramatic volume
     * increase the user hears.
     *
     * This method is intentionally narrow: it only calls
     * [ReplayGainAudioProcessor.setGainImmediate] to restore the right level, which also drops
     * the pending gain for the next track. It does not queue it again here, because the seek's
     * flush has not run yet; the service calls [queueNextTrackGain] on the next STATE_READY, once
     * the flush is over.
     */
    @JvmStatic
    fun reapplyCurrentTrackGain(player: Player) {
        val currentItem = player.currentMediaItem
        if (currentItem == null) {
            Log.d(TAG, "reapplyCurrentTrackGain: no current item, skipping")
            return
        }

        // Fast path: server-supplied RG on the MediaItem (OpenSubsonic).
        val serverInfo = extractServerInfo(currentItem)
        if (serverInfo != null) {
            val gains = serverInfoToGains(serverInfo)
            val gain = resolveGain(player, gains)
            val peak = resolvePeak(player, gains)
            val totalGain = computeTotalGain(gain, peak)
            Log.d(TAG, "reapplyCurrentTrackGain: server RG for ${currentItem.mediaId} totalGain=$totalGain")
            audioProcessor.setGainImmediate(totalGain)
            return
        }

        // Fallback: tag-based gains from the in-memory cache.
        val cached = gainDataMap[currentItem.mediaId]
        if (cached != null) {
            val gain = resolveGain(player, cached)
            if (gain != 0f) {
                val peak = resolvePeak(player, cached)
                val totalGain = computeTotalGain(gain, peak)
                Log.d(TAG, "reapplyCurrentTrackGain: cache hit for ${currentItem.mediaId} totalGain=$totalGain")
                audioProcessor.setGainImmediate(totalGain)
                return
            }
            // Cache entry exists but gain is zero (empty/poisoned). Fall through
            // to the "no data" case and keep the current gain unchanged.
            Log.d(TAG, "reapplyCurrentTrackGain: cache hit but gain=0 for ${currentItem.mediaId}, keeping current gain")
            return
        }

        // No data available yet — leave the current gain unchanged rather than
        // snapping to an arbitrary value.  onTracksChanged / the late-prefetch
        // callback will apply the correct gain once data arrives.
        Log.d(TAG, "reapplyCurrentTrackGain: no cached data for ${currentItem.mediaId}, keeping current gain")
    }

    /**
     * Vuelve a preparar la ganancia de la siguiente pista. Un salto dentro de la pista la borra
     * (ver reapplyCurrentTrackGain); sin esto la siguiente empezaría con la ganancia de esta.
     */
    @JvmStatic
    fun queueNextTrackGain(player: Player) {
        queuePendingForNextTrack(player)
    }

    private fun queuePendingForNextTrack(player: Player) {
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET) return
        val nextItem = player.getMediaItemAt(nextIndex)

        val gains = gainDataMap[nextItem.mediaId]
        val resolvedGain = if (gains != null) resolveGainForNextTrack(player, gains) else 0f

        if (resolvedGain == 0f) {
            if (gains == null) {
                // No data cached yet — data may arrive via prefetch or onTracksChanged.
                // Carry over the current track's gain so there is no sudden change at
                // the boundary; the correct value will be applied once data arrives.
                Log.d(TAG, "queuePendingForNextTrack: no RG data yet for ${nextItem.mediaId}, carrying over current gain")
                return
            }
            // gains != null but resolvedGain == 0: we have confirmed the next track
            // has no ReplayGain data. Queue preamp-only so the gapless transition
            // applies the correct baseline instead of inheriting the current track's
            // gain level.
            val preampOnly = computeTotalGain(0f, 0f)
            audioProcessor.setPendingGain(preampOnly)
            Log.d(TAG, "queuePendingForNextTrack: no RG tags for ${nextItem.mediaId}, queuing preamp-only totalGain=$preampOnly")
            return
        }

        val totalGain = computeTotalGain(resolvedGain, resolvePeakForNextTrack(player, gains!!))
        audioProcessor.setPendingGain(totalGain)
    }

    private fun extractMetadata(tracks: Tracks?): List<Metadata> {
        val result = ArrayList<Metadata>()
        if (tracks == null) return result
        for (group in tracks.groups) {
            val trackGroup = group.mediaTrackGroup
            for (j in 0 until trackGroup.length) {
                group.getTrackFormat(j).metadata?.let { result.add(it) }
            }
        }
        return result
    }

    private fun extractMetadata(trackGroups: TrackGroupArray?): List<Metadata> {
        val result = ArrayList<Metadata>()
        if (trackGroups == null) return result
        for (i in 0 until trackGroups.length) {
            val group = trackGroups.get(i)
            for (j in 0 until group.length) {
                group.getFormat(j).metadata?.let { result.add(it) }
            }
        }
        return result
    }

    private fun getReplayGains(metadataList: List<Metadata>?): List<ReplayGain> {
        val id3Gains = ReplayGain()
        val fallbackGains = ReplayGain()

        if (metadataList != null) {
            for (metadata in metadataList) {
                for (j in 0 until metadata.length()) {
                    val entry = metadata.get(j)
                    if (!isReplayGainEntry(entry)) continue
                    val isId3 = entry is TextInformationFrame || entry is InternalFrame
                    mergeIntoReplayGain(entry, if (isId3) id3Gains else fallbackGains)
                }
            }
        }

        return listOf(id3Gains, fallbackGains)
    }

    private fun isReplayGainEntry(entry: Metadata.Entry): Boolean {
        val upper = entry.toString().uppercase(Locale.ROOT)
        return tags.any { upper.contains(it) }
    }

    private fun mergeIntoReplayGain(entry: Metadata.Entry, target: ReplayGain) {
        val str = when (entry) {
            is InternalFrame -> entry.description + entry.text
            is TextInformationFrame -> {
                val desc = entry.description ?: entry.id
                desc + (if (entry.values.isNotEmpty()) entry.values[0] else "")
            }
            else -> entry.toString()
        }

        val upper = str.uppercase(Locale.ROOT)

        if (upper.contains(tags[0])) target.trackGain = parseReplayGainTag(str)
        if (upper.contains(tags[1])) target.albumGain = parseReplayGainTag(str)
        if (upper.contains(tags[2])) target.trackGain = parseReplayGainTag(str) / 256f + 5f
        if (upper.contains(tags[3])) target.albumGain = parseReplayGainTag(str) / 256f + 5f
        if (upper.contains(tags[4])) target.trackPeak = parseReplayGainTag(str)
        if (upper.contains(tags[5])) target.albumPeak = parseReplayGainTag(str)
    }

    private fun parseReplayGainTag(entry: String): Float {
        val lastMatch = TAG_VALUE.findAll(entry.trim()).lastOrNull()?.groupValues?.get(1)
        return lastMatch?.toFloatOrNull() ?: 0f
    }

    private fun resolveGain(player: Player, gains: List<ReplayGain>?): Float {
        val mode = Preferences.getReplayGainMode()
        if (mode == "disabled" || gains.isNullOrEmpty()) return 0f
        return when (mode ?: "") {
            "track" -> resolveTrackGain(gains)
            "album" -> resolveAlbumGain(gains)
            "auto" -> if (areTracksConsecutive(player)) resolveAlbumGain(gains) else resolveTrackGain(gains)
            else -> 0f
        }
    }

    private fun resolveGainForNextTrack(player: Player, gains: List<ReplayGain>?): Float {
        val mode = Preferences.getReplayGainMode()
        if (mode == "disabled" || gains.isNullOrEmpty()) return 0f
        return when (mode ?: "") {
            "track" -> resolveTrackGain(gains)
            "album" -> resolveAlbumGain(gains)
            "auto" -> if (areCurrentAndNextConsecutive(player)) resolveAlbumGain(gains) else resolveTrackGain(gains)
            else -> 0f
        }
    }

    private fun resolveTrackGain(gains: List<ReplayGain>): Float {
        val primary = gains[0].trackGain
        val secondary = gains[1].trackGain
        return if (primary != 0f) primary else secondary
    }

    private fun resolveAlbumGain(gains: List<ReplayGain>): Float {
        val primary = gains[0].albumGain
        val secondary = gains[1].albumGain
        val album = if (primary != 0f) primary else secondary
        return if (album != 0f) album else resolveTrackGain(gains)
    }

    private fun resolvePeak(player: Player, gains: List<ReplayGain>?): Float {
        val mode = Preferences.getReplayGainMode()
        if (mode == "disabled" || gains.isNullOrEmpty()) return 0f
        val useAlbum = mode == "album" || (mode == "auto" && areTracksConsecutive(player))
        return resolveTrackOrAlbumPeak(gains, useAlbum)
    }

    private fun resolvePeakForNextTrack(player: Player, gains: List<ReplayGain>?): Float {
        val mode = Preferences.getReplayGainMode()
        if (mode == "disabled" || gains.isNullOrEmpty()) return 0f
        val useAlbum = mode == "album" || (mode == "auto" && areCurrentAndNextConsecutive(player))
        return resolveTrackOrAlbumPeak(gains, useAlbum)
    }

    private fun resolveTrackOrAlbumPeak(gains: List<ReplayGain>, useAlbum: Boolean): Float {
        if (useAlbum) {
            val primary = gains[0].albumPeak
            val secondary = gains[1].albumPeak
            val albumPeak = if (primary != 0f) primary else secondary
            if (albumPeak != 0f) return albumPeak
        }
        val primary = gains[0].trackPeak
        val secondary = gains[1].trackPeak
        return if (primary != 0f) primary else secondary
    }

    /** Checks if the current and previous tracks share the same album. */
    private fun areTracksConsecutive(player: Player): Boolean {
        val current = player.currentMediaItem ?: return false
        val prevIdx = player.previousMediaItemIndex
        if (prevIdx == C.INDEX_UNSET) return false
        val prev = player.getMediaItemAt(prevIdx)
        val currentAlbum = current.mediaMetadata.albumTitle ?: return false
        val prevAlbum = prev.mediaMetadata.albumTitle ?: return false
        return prevAlbum.toString() == currentAlbum.toString()
    }

    /** Checks if the current and NEXT tracks share the same album. */
    private fun areCurrentAndNextConsecutive(player: Player): Boolean {
        val current = player.currentMediaItem ?: return false
        val nextIdx = player.nextMediaItemIndex
        if (nextIdx == C.INDEX_UNSET) return false
        val next = player.getMediaItemAt(nextIdx)
        val currentAlbum = current.mediaMetadata.albumTitle ?: return false
        val nextAlbum = next.mediaMetadata.albumTitle ?: return false
        return currentAlbum.toString() == nextAlbum.toString()
    }

    // Total gain computation (preamp + clipping prevention)

    private fun computeTotalGain(gain: Float, peak: Float): Float {
        val preamp = Preferences.getLoudnessPreamp()
        var totalGain = gain + preamp

        if (Preferences.isReplayGainPreventClipping() && peak > 0f) {
            val maxGainForPeak = -(20.0 * log10(peak.toDouble())).toFloat()
            if (totalGain > maxGainForPeak) totalGain = maxGainForPeak
        }

        return totalGain.coerceIn(-60f, 15f)
    }

    /**
     * Reads OpenSubsonic ReplayGain info from the MediaItem's extras bundle (populated at mapping
     * time from the `replayGain` object on the server's Child response). Returns null if the
     * server didn't provide data, if the data carries no meaningful values, or if the bundle is
     * missing.
     */
    private fun extractServerInfo(item: MediaItem?): ReplayGainInfo? {
        val extras = item?.mediaMetadata?.extras
        if (!ReplayGainBundleUtil.isPresent(extras)) return null
        val info = ReplayGainBundleUtil.fromBundle(extras)
        return if (info != null && info.hasAnyValue()) info else null
    }

    private fun serverInfoToGains(info: ReplayGainInfo): List<ReplayGain> {
        val primary = ReplayGain()
        info.trackGain?.let { primary.trackGain = it }
        info.albumGain?.let { primary.albumGain = it }
        info.trackPeak?.let { primary.trackPeak = it }
        info.albumPeak?.let { primary.albumPeak = it }

        val secondary = ReplayGain()
        info.fallbackGain?.let {
            secondary.trackGain = it
            secondary.albumGain = it
        }

        return listOf(primary, secondary)
    }
}
