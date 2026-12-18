package io.github.jimenezgarciaca.nav4android.database.dao

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlist")
    fun getAll(): LiveData<List<Playlist>>

    @Query("SELECT * FROM playlist")
    fun getAllSync(): List<Playlist>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(playlist: Playlist)

    // Insert only if the row is absent. REPLACE would delete-then-reinsert an existing
    // playlist, which fails the playlist_song foreign key when its songs already exist
    // (and can race when several callers cache the same playlist at once). Used to make
    // sure a deep-linked playlist's row exists before caching its songs. See issue #729.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertIfAbsent(playlist: Playlist)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(playlists: List<Playlist>)

    @Delete
    fun delete(playlist: Playlist)

    @Query("DELETE FROM playlist WHERE id = :playlistId")
    fun deleteById(playlistId: String?)

    @Query("DELETE FROM playlist")
    fun deleteAll()

    @Query("SELECT coverArt FROM playlist WHERE id = :playlistId")
    fun getPlaylistCoverArtId(playlistId: String?): String?

    /**
     * The visibility the server last reported for this playlist, or null when there is no cached
     * value for it. The full playlist list refreshes this row on every load, so it is the newest
     * value the app has without asking the server again.
     */
    @Query("SELECT isUniversal FROM playlist WHERE id = :playlistId")
    fun isPlaylistPublic(playlistId: String?): Boolean?

    @Query("UPDATE playlist SET name = :newName WHERE id = :playlistId")
    fun updateName(playlistId: String?, newName: String?)

    @Query("UPDATE playlist SET lastPlayed = :timestamp WHERE id = :playlistId")
    fun updateLastPlayed(playlistId: String?, timestamp: Long)

    @Query("UPDATE playlist SET isUniversal = :isUniversal WHERE id = :playlistId")
    fun updateVisibility(playlistId: String?, isUniversal: Boolean?)

    /** Full list query used by PlaylistCatalogueFragment. */
    @Query(
        "SELECT p.*, (pp.playlistId IS NOT NULL) AS isPinned " +
            "FROM playlist p " +
            "LEFT JOIN pinned_playlist pp ON p.id = pp.playlistId " +
            "ORDER BY " +
            "CASE WHEN :sortMethod = 'ORDER_BY_RANDOM' THEN RANDOM() END ASC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_PINNED' THEN pp.playlistId IS NOT NULL END DESC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_NAME' THEN p.name END ASC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_DATE' THEN p.created END DESC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_SONGS' THEN p.songCount END DESC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_LAST_PLAYED' THEN p.lastPlayed END DESC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_LAST_UPDATED' THEN p.changed END DESC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_BOTH' THEN MAX(p.lastPlayed, IFNULL(p.changed, 0)) END DESC"
    )
    fun getSortedPlaylists(sortMethod: String?): LiveData<List<Playlist>>

    /**
     * Preview query used by HomeViewModel.
     * Includes a LIMIT clause to only return a subset (e.g., 5 items).
     */
    @Query(
        "SELECT p.*, (pp.playlistId IS NOT NULL) AS isPinned " +
            "FROM playlist p " +
            "LEFT JOIN pinned_playlist pp ON p.id = pp.playlistId " +
            "ORDER BY " +
            "CASE WHEN :sortMethod = 'ORDER_BY_RANDOM' THEN RANDOM() END ASC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_PINNED' THEN pp.playlistId IS NOT NULL END DESC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_NAME' THEN p.name END ASC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_DATE' THEN p.created END DESC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_SONGS' THEN p.songCount END DESC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_LAST_PLAYED' THEN p.lastPlayed END DESC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_LAST_UPDATED' THEN p.changed END DESC, " +
            "CASE WHEN :sortMethod = 'ORDER_BY_BOTH' THEN MAX(p.lastPlayed, IFNULL(p.changed, 0)) END DESC " +
            "LIMIT :limit"
    )
    fun getSortedPlaylistsPreview(sortMethod: String?, limit: Int): LiveData<List<Playlist>>
}
