package io.github.jimenezgarciaca.nav4android.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Ignore
import androidx.room.Index
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist

@Keep
@Entity(
    tableName = "playlist_song",
    primaryKeys = ["playlist_id", "id"],
    foreignKeys = [
        ForeignKey(
            entity = Playlist::class,
            parentColumns = ["id"],
            childColumns = ["playlist_id"]
        )
    ],
    indices = [Index("playlist_id")]
)
class PlaylistSong(
    @ColumnInfo(name = "playlist_id")
    var playlistId: String,
    @ColumnInfo(name = "id")
    var id: String,
    @ColumnInfo(name = "title")
    var title: String?,
    @ColumnInfo(name = "artist")
    var artist: String?,
    @ColumnInfo(name = "album")
    var album: String?,
    @ColumnInfo(name = "track")
    var track: Int?,
    @ColumnInfo(name = "cover_art_id")
    var coverArtId: String?,
    @ColumnInfo(name = "duration")
    var duration: Int?,
    @ColumnInfo(name = "album_id")
    var albumId: String?,
    @ColumnInfo(name = "artist_id")
    var artistId: String?,
) {
    @Ignore
    constructor(playlistId: String, child: Child) : this(
        playlistId,
        child.id,
        child.title,
        child.artist,
        child.album,
        child.track,
        child.coverArtId,
        child.duration,
        child.albumId,
        child.artistId,
    )
}
