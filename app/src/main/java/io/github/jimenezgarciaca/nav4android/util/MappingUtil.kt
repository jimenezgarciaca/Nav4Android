package io.github.jimenezgarciaca.nav4android.util

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import com.google.common.collect.ImmutableList
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.provider.AlbumArtContentProvider
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.InternetRadioStation
import java.util.Date

@OptIn(markerClass = [UnstableApi::class])
object MappingUtil {
    private const val TAG = "MappingUtil"

    @JvmStatic
    fun mapMediaItems(items: List<Child>): List<MediaItem> {
        val mediaItems = ArrayList<MediaItem>()
        for (item in items) {
            try {
                mediaItems.add(mapMediaItem(item))
            } catch (e: Exception) {
                // A single un-mappable saved song (e.g. a cached queue entry whose
                // Subsonic data lost fields after a server/library change) must not
                // abort the whole batch. This runs during play-queue restore in
                // MediaService.onCreate, so a thrown exception crashed the app on
                // launch. Skip the bad item and keep the rest. See issue #705.
                Log.e(TAG, "Skipping un-mappable song in queue restore: ${item.id}", e)
            }
        }
        return mediaItems
    }

    /**
     * Where a stored queue row ended up in a mapped list, or -1 when it is not there.
     * mapMediaItems drops songs it cannot map, so a row's stored track order is not a
     * position in the list it returns.
     */
    @JvmStatic
    fun indexOfMediaId(items: List<MediaItem>, mediaId: String?): Int =
        items.indexOfFirst { it.mediaId == mediaId }

    @JvmStatic
    fun mapMediaItem(media: Child): MediaItem {
        try {
            val downloaded = getCachedDownloads()[media.id]
            val effective: Child = downloaded ?: media

            val uri = getUri(media)
            val coverArtId = effective.coverArtId
            val artworkUri: Uri? = if (coverArtId != null) AlbumArtContentProvider.contentUri(coverArtId) else null

            val bundle = Bundle()
            bundle.putString("id", effective.id)
            bundle.putString("parentId", effective.parentId)
            bundle.putBoolean("isDir", effective.isDir)

            bundle.putString("title", media.title)
            bundle.putString("album", media.album)
            bundle.putString("artist", media.artist)

            bundle.putInt("track", media.track ?: 0)
            bundle.putInt("year", media.year ?: 0)
            bundle.putString("genre", media.genre)
            bundle.putString("coverArtId", coverArtId)
            bundle.putLong("size", effective.size ?: 0)
            bundle.putString("contentType", effective.contentType)
            bundle.putString("suffix", effective.suffix)
            bundle.putString("transcodedContentType", effective.transcodedContentType)
            bundle.putString("transcodedSuffix", effective.transcodedSuffix)
            bundle.putInt("duration", effective.duration ?: 0)
            bundle.putInt("bitrate", effective.bitrate ?: 0)
            bundle.putInt("samplingRate", effective.samplingRate ?: 0)
            bundle.putInt("bitDepth", effective.bitDepth ?: 0)
            bundle.putString("path", effective.path)
            bundle.putBoolean("isVideo", effective.isVideo)
            bundle.putInt("userRating", media.userRating ?: 0)
            bundle.putDouble("averageRating", media.averageRating ?: 0.0)
            bundle.putLong("playCount", media.playCount ?: 0)
            bundle.putInt("discNumber", media.discNumber ?: 0)
            bundle.putLong("created", media.created?.time ?: 0)
            bundle.putLong("starred", media.starred?.time ?: 0)
            bundle.putString("albumId", media.albumId)
            bundle.putString("albumArtist", media.albumArtist)
            bundle.putString("artistId", media.artistId)
            bundle.putString("type", Constants.MEDIA_TYPE_MUSIC)
            bundle.putLong("bookmarkPosition", media.bookmarkPosition ?: 0)
            bundle.putInt("originalWidth", media.originalWidth ?: 0)
            bundle.putInt("originalHeight", media.originalHeight ?: 0)
            bundle.putString("uri", uri.toString())

            // Pack ReplayGain data from the server response so ReplayGainUtil
            // can apply gain synchronously at track transitions without a
            // MetadataRetriever round-trip.
            ReplayGainBundleUtil.writeToBundle(bundle, media.replayGain)

            bundle.putString("assetLinkSong", AssetLinkUtil.buildLink(AssetLinkUtil.TYPE_SONG, media.id))
            bundle.putString("assetLinkAlbum", media.albumId?.let { AssetLinkUtil.buildLink(AssetLinkUtil.TYPE_ALBUM, it) })
            bundle.putString("assetLinkArtist", media.artistId?.let { AssetLinkUtil.buildLink(AssetLinkUtil.TYPE_ARTIST, it) })
            bundle.putString("assetLinkGenre", AssetLinkUtil.buildLink(AssetLinkUtil.TYPE_GENRE, media.genre))
            val year = media.year
            bundle.putString(
                "assetLinkYear",
                if (year != null && year != 0) AssetLinkUtil.buildLink(AssetLinkUtil.TYPE_YEAR, year.toString()) else null
            )

            val starred = media.starred
            return MediaItem.Builder()
                .setMediaId(media.id)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(media.title)
                        .setTrackNumber(media.track ?: 0)
                        .setDiscNumber(media.discNumber ?: 0)
                        .setReleaseYear(media.year ?: 0)
                        .setAlbumTitle(media.album)
                        .setArtist(media.artist)
                        .setArtworkUri(artworkUri)
                        .setUserRating(
                            HeartRating(
                                FavoriteRegistry.resolve(
                                    FavoriteRegistry.Kind.SONG,
                                    media.id,
                                    starred != null && starred.time > 0
                                )
                            )
                        )
                        .setSupportedCommands(
                            ImmutableList.of(
                                Constants.CUSTOM_COMMAND_TOGGLE_HEART_ON,
                                Constants.CUSTOM_COMMAND_TOGGLE_HEART_OFF
                            )
                        )
                        .setExtras(bundle)
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .build()
                )
                .setRequestMetadata(
                    MediaItem.RequestMetadata.Builder()
                        .setMediaUri(uri)
                        .setExtras(bundle)
                        .build()
                )
                .setMimeType(MimeTypes.BASE_TYPE_AUDIO)
                .setUri(uri)
                .build()
        } catch (e: Exception) {
            Log.e(
                TAG,
                "Failed to map song to MediaItem. Problematic Song ID: ${media.id}, Title: ${media.title}. " +
                    "Inspect this song's Subsonic data for missing fields.",
                e
            )
            throw RuntimeException("Mapping failed for song ID: ${media.id}", e)
        }
    }

    @JvmStatic
    fun mapMediaItem(old: MediaItem): MediaItem {
        val mediaId = old.requestMetadata.extras?.getString("id")

        if (mediaId != null && getCachedDownloads()[mediaId] != null) {
            // If the track is downloaded, re-map it from its Child representation.
            // This ensures that the MediaItem picks up the downloaded metadata (bitrate, suffix)
            // and the local URI.
            mapToChild(old)?.let { return mapMediaItem(it) }
        }

        val uri = old.requestMetadata.mediaUri?.let { MusicUtil.updateStreamUri(it) }
        return MediaItem.Builder()
            .setMediaId(old.mediaId)
            .setMediaMetadata(old.mediaMetadata)
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder()
                    .setMediaUri(uri)
                    .setExtras(old.requestMetadata.extras)
                    .build()
            )
            .setMimeType(MimeTypes.BASE_TYPE_AUDIO)
            .setUri(uri)
            .build()
    }

    @JvmStatic
    fun mapMediaItems(items: List<Child>, parentId: String?): List<MediaItem> =
        items.map { mapMediaItem(it, parentId) }

    @JvmStatic
    fun mapMediaItem(item: Child, parentId: String?): MediaItem {
        val mediaItem = mapMediaItem(item)

        val extras = mediaItem.mediaMetadata.extras?.let { Bundle(it) } ?: Bundle()
        extras.putString("parent_id", parentId)

        val metadata = mediaItem.mediaMetadata.buildUpon().setExtras(extras).build()
        val requestMetadata = mediaItem.requestMetadata.buildUpon().setExtras(extras).build()

        return mediaItem.buildUpon()
            .setMediaId(item.id)
            .setMediaMetadata(metadata)
            .setRequestMetadata(requestMetadata)
            .build()
    }

    @JvmStatic
    fun mapDownloads(items: List<Child>): List<MediaItem> = items.map { mapDownload(it) }

    @JvmStatic
    fun mapDownload(media: Child): MediaItem {
        // Una vez: getDownloadUri lee la tabla.
        val downloadUri = if (Preferences.preferTranscodedDownload()) {
            MusicUtil.getTranscodedDownloadUri(media.id)
        } else {
            MusicUtil.getDownloadUri(media.id)
        }

        val bundle = Bundle()
        bundle.putInt("samplingRate", media.samplingRate ?: 0)
        bundle.putInt("bitDepth", media.bitDepth ?: 0)

        return MediaItem.Builder()
            .setMediaId(media.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(media.title)
                    .setTrackNumber(media.track ?: 0)
                    .setDiscNumber(media.discNumber ?: 0)
                    .setReleaseYear(media.year ?: 0)
                    .setAlbumTitle(media.album)
                    .setArtist(media.artist)
                    .setExtras(bundle)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .build()
            )
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder()
                    .setExtras(bundle)
                    .setMediaUri(downloadUri)
                    .build()
            )
            .setMimeType(MimeTypes.BASE_TYPE_AUDIO)
            .setUri(downloadUri)
            .build()
    }

    @JvmStatic
    fun mapInternetRadioStation(internetRadioStation: InternetRadioStation): MediaItem {
        val uri = Uri.parse(internetRadioStation.streamUrl)
        var artworkUri: Uri? = null
        var coverArtId: String? = null

        val stationId = internetRadioStation.id
        if (stationId != null) {
            val localCover = RadioCoverArtDownloader.getLocalCoverFile(stationId)
            if (localCover.exists()) {
                // Serve via the content provider (not a file:// uri into app-private storage) so
                // cross-process consumers (SystemUI media controls, Android Auto) can read it.
                // The ?v=<mtime> busts caches when the cover is edited. coverArtId stays null on
                // purpose: it drives server getCoverArt loads (e.g. the widget), and a local cover
                // has no server id — the artworkUri above already carries it.
                artworkUri = AlbumArtContentProvider.contentUri("rl_$stationId").buildUpon()
                    .appendQueryParameter("v", localCover.lastModified().toString())
                    .build()
            }
        }

        val coverArt = internetRadioStation.coverArt
        if (artworkUri == null && !coverArt.isNullOrEmpty()) {
            coverArtId = coverArt
            artworkUri = AlbumArtContentProvider.contentUri(coverArt)
        }

        val homePageUrl = internetRadioStation.homePageUrl
        if (artworkUri == null && !homePageUrl.isNullOrEmpty() && MusicUtil.isImageUrl(homePageUrl)) {
            val id = AlbumArtContentProvider.radioArtworkId(homePageUrl)
            coverArtId = id
            artworkUri = AlbumArtContentProvider.contentUri(id)
        }

        val bundle = Bundle()
        bundle.putString("id", stationId)
        bundle.putString("title", internetRadioStation.name)
        bundle.putString("stationName", internetRadioStation.name)
        bundle.putString("uri", uri.toString())
        bundle.putString("type", Constants.MEDIA_TYPE_RADIO)
        bundle.putString("coverArtId", coverArtId)
        if (homePageUrl != null) bundle.putString("homepageUrl", homePageUrl)

        return MediaItem.Builder()
            .setMediaId(stationId ?: MediaItem.DEFAULT_MEDIA_ID)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(internetRadioStation.name)
                    .setArtworkUri(artworkUri)
                    .setExtras(bundle)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .build()
            )
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder()
                    .setMediaUri(uri)
                    .setExtras(bundle)
                    .build()
            )
            .setUri(uri)
            .build()
    }

    @JvmStatic
    fun mapToChild(item: MediaItem?): Child? {
        if (item == null) return null

        val extras = item.mediaMetadata.extras
        val id = extras?.getString("id") ?: item.mediaId

        val child = Child(id)

        if (extras != null) {
            child.parentId = extras.getString("parentId")
            child.isDir = extras.getBoolean("isDir")
            child.title = extras.getString("title")
            child.album = extras.getString("album")
            child.artist = extras.getString("artist")
            child.genre = extras.getString("genre")
            child.coverArtId = extras.getString("coverArtId")
            child.contentType = extras.getString("contentType")
            child.suffix = extras.getString("suffix")
            child.transcodedContentType = extras.getString("transcodedContentType")
            child.transcodedSuffix = extras.getString("transcodedSuffix")
            child.path = extras.getString("path")
            child.isVideo = extras.getBoolean("isVideo")
            child.albumId = extras.getString("albumId")
            child.albumArtist = extras.getString("albumArtist")
            child.artistId = extras.getString("artistId")
            child.type = extras.getString("type")

            if (extras.containsKey("track")) child.track = extras.getInt("track")
            if (extras.containsKey("year")) child.year = extras.getInt("year")
            if (extras.containsKey("size")) child.size = extras.getLong("size")
            if (extras.containsKey("duration")) child.duration = extras.getInt("duration")
            if (extras.containsKey("bitrate")) child.bitrate = extras.getInt("bitrate")
            if (extras.containsKey("samplingRate")) child.samplingRate = extras.getInt("samplingRate")
            if (extras.containsKey("bitDepth")) child.bitDepth = extras.getInt("bitDepth")
            if (extras.containsKey("userRating")) child.userRating = extras.getInt("userRating")
            if (extras.containsKey("averageRating")) child.averageRating = extras.getDouble("averageRating")
            if (extras.containsKey("playCount")) child.playCount = extras.getLong("playCount")
            if (extras.containsKey("discNumber")) child.discNumber = extras.getInt("discNumber")
            if (extras.containsKey("bookmarkPosition")) child.bookmarkPosition = extras.getLong("bookmarkPosition")
            if (extras.containsKey("originalWidth")) child.originalWidth = extras.getInt("originalWidth")
            if (extras.containsKey("originalHeight")) child.originalHeight = extras.getInt("originalHeight")

            val createdTime = extras.getLong("created", 0)
            if (createdTime != 0L) child.created = Date(createdTime)

            val starredTime = extras.getLong("starred", 0)
            if (starredTime != 0L) child.starred = Date(starredTime)

            // Rehydrate OpenSubsonic ReplayGain info if the bundle carries it.
            child.replayGain = ReplayGainBundleUtil.fromBundle(extras)
        }

        // Fallbacks
        val metadata = item.mediaMetadata
        if (child.title == null) metadata.title?.let { child.title = it.toString() }
        if (child.artist == null) metadata.artist?.let { child.artist = it.toString() }
        if (child.album == null) metadata.albumTitle?.let { child.album = it.toString() }
        if (child.track == null) metadata.trackNumber?.let { child.track = it }
        if (child.discNumber == null) metadata.discNumber?.let { child.discNumber = it }
        if (child.year == null) metadata.releaseYear?.let { child.year = it }

        return child
    }

    // One second memo of the download table so a mapping burst does one query instead of
    // a Thread spawn and join per song. A download finishing inside the window streams for it.
    private const val DOWNLOAD_CACHE_TTL_MS = 1000L

    @Volatile
    private var cachedDownloads: Map<String, Download>? = null

    @Volatile
    private var cachedDownloadsAt = -1L

    @JvmStatic
    fun getCachedDownloads(): Map<String, Download> {
        val cache = cachedDownloads
        val now = SystemClock.elapsedRealtime()
        if (cache != null && cachedDownloadsAt >= 0 && now - cachedDownloadsAt < DOWNLOAD_CACHE_TTL_MS) return cache

        val map = HashMap<String, Download>()
        for (download in DownloadRepository().getAllDownloads()) {
            map[download.id] = download
        }
        cachedDownloads = map
        cachedDownloadsAt = now
        return map
    }

    private fun getUri(media: Child): Uri {
        val localUri = getCachedDownloads()[media.id]?.downloadUri
        if (!localUri.isNullOrEmpty()) {
            val local = Uri.parse(localUri)
            // Un fichero de la carpeta propia borrado fuera de la app: mejor por streaming que no sonar.
            if (!ExternalAudioReader.isKnownMissing(local)) return local
        }

        // Legacy check for external directory, i think this was broken/buggy
        if (Preferences.getDownloadDirectoryUri() != null) {
            ExternalAudioReader.getUri(media)?.let { return it }
        }

        // Fallback to streaming
        return MusicUtil.getStreamUri(media.id)
    }

    @JvmStatic
    fun observeExternalAudioRefresh(owner: LifecycleOwner?, onRefresh: Runnable?) {
        if (owner == null || onRefresh == null) return
        ExternalAudioReader.getRefreshEvents().observe(owner) { onRefresh.run() }
    }
}
