package io.github.jimenezgarciaca.nav4android.model

import androidx.annotation.Keep
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.InternetRadioStation
import io.github.jimenezgarciaca.nav4android.subsonic.models.ReplayGainInfo
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.MappingUtil
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import java.util.Date

@UnstableApi
@Keep
@Entity(tableName = "session_media_item")
class SessionMediaItem() {
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "index")
    var index: Int = 0

    @ColumnInfo(name = "id")
    var id: String? = null

    @ColumnInfo(name = "parent_id")
    var parentId: String? = null

    @ColumnInfo(name = "is_dir")
    var isDir: Boolean = false

    @ColumnInfo
    var title: String? = null

    @ColumnInfo
    var album: String? = null

    @ColumnInfo
    var artist: String? = null

    @ColumnInfo
    var track: Int? = null

    @ColumnInfo
    var year: Int? = null

    @ColumnInfo
    var genre: String? = null

    @ColumnInfo(name = "cover_art_id")
    var coverArtId: String? = null

    @ColumnInfo
    var size: Long? = null

    @ColumnInfo(name = "content_type")
    var contentType: String? = null

    @ColumnInfo
    var suffix: String? = null

    @ColumnInfo("transcoding_content_type")
    var transcodedContentType: String? = null

    @ColumnInfo(name = "transcoded_suffix")
    var transcodedSuffix: String? = null

    @ColumnInfo
    var duration: Int? = null

    @ColumnInfo("bitrate")
    var bitrate: Int? = null

    @ColumnInfo
    var path: String? = null

    @ColumnInfo(name = "is_video")
    var isVideo: Boolean = false

    @ColumnInfo(name = "user_rating")
    var userRating: Int? = null

    @ColumnInfo(name = "average_rating")
    var averageRating: Double? = null

    @ColumnInfo(name = "play_count")
    var playCount: Long? = null

    @ColumnInfo(name = "disc_number")
    var discNumber: Int? = null

    @ColumnInfo
    var created: Date? = null

    @ColumnInfo
    var starred: Date? = null

    @ColumnInfo(name = "album_id")
    var albumId: String? = null

    @ColumnInfo(name = "artist_id")
    var artistId: String? = null

    @ColumnInfo
    var type: String? = null

    @ColumnInfo(name = "bookmark_position")
    var bookmarkPosition: Long? = null

    @ColumnInfo(name = "original_width")
    var originalWidth: Int? = null

    @ColumnInfo(name = "original_height")
    var originalHeight: Int? = null

    @ColumnInfo(name = "stream_id")
    var streamId: String? = null

    @ColumnInfo(name = "stream_url")
    var streamUrl: String? = null

    @ColumnInfo(name = "timestamp")
    var timestamp: Long? = null

    @Embedded(prefix = "rg_")
    var replayGain: ReplayGainInfo? = null

    constructor(child: Child) : this() {
        id = child.id
        parentId = child.parentId
        isDir = child.isDir
        title = child.title
        album = child.album
        artist = child.artist
        track = child.track
        year = child.year
        genre = child.genre
        coverArtId = child.coverArtId
        size = child.size
        contentType = child.contentType
        suffix = child.suffix
        transcodedContentType = child.transcodedContentType
        transcodedSuffix = child.transcodedSuffix
        duration = child.duration
        bitrate = child.bitrate
        path = child.path
        isVideo = child.isVideo
        userRating = child.userRating
        averageRating = child.averageRating
        playCount = child.playCount
        discNumber = child.discNumber
        created = child.created
        starred = child.starred
        albumId = child.albumId
        artistId = child.artistId
        type = Constants.MEDIA_TYPE_MUSIC
        bookmarkPosition = child.bookmarkPosition
        originalWidth = child.originalWidth
        originalHeight = child.originalHeight
        replayGain = child.replayGain
    }

    constructor(internetRadioStation: InternetRadioStation) : this() {
        id = internetRadioStation.id
        title = internetRadioStation.name
        streamUrl = internetRadioStation.streamUrl
        type = Constants.MEDIA_TYPE_RADIO

        val homePageUrl = internetRadioStation.homePageUrl
        if (homePageUrl != null && homePageUrl.isNotEmpty() && MusicUtil.isImageUrl(homePageUrl)) {
            val encodedUrl = android.util.Base64.encodeToString(
                homePageUrl.toByteArray(java.nio.charset.StandardCharsets.UTF_8),
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP
            )
            coverArtId = "ir_$encodedUrl"
        }
    }

    /**
     * Elemento reproducible de la fila. Se mapea como en el resto de la aplicación
     * (MappingUtil), que conoce las descargas: una canción descargada suena desde el archivo.
     */
    fun getMediaItem(): MediaItem =
        if (type == Constants.MEDIA_TYPE_RADIO) MappingUtil.mapInternetRadioStation(toInternetRadioStation())
        else MappingUtil.mapMediaItem(toChild())

    fun toChild(): Child = Child(
        id = id ?: "",
        parentId = parentId,
        isDir = isDir,
        title = title,
        album = album,
        artist = artist,
        track = track,
        year = year,
        genre = genre,
        coverArtId = coverArtId,
        size = size,
        contentType = contentType,
        suffix = suffix,
        transcodedContentType = transcodedContentType,
        transcodedSuffix = transcodedSuffix,
        duration = duration,
        bitrate = bitrate,
        path = path,
        isVideo = isVideo,
        userRating = userRating,
        averageRating = averageRating,
        playCount = playCount,
        discNumber = discNumber,
        created = created,
        starred = starred,
        albumId = albumId,
        artistId = artistId,
        type = type,
        bookmarkPosition = bookmarkPosition,
        originalWidth = originalWidth,
        originalHeight = originalHeight,
        replayGain = replayGain
    )

    // coverArtId guarda la carátula derivada de la página de la emisora ("ir_…"), que
    // mapInternetRadioStation usa tal cual.
    fun toInternetRadioStation(): InternetRadioStation = InternetRadioStation(
        id = id,
        name = title,
        streamUrl = streamUrl,
        coverArt = coverArtId
    )
}