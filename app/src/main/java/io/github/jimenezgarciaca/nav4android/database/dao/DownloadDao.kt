package io.github.jimenezgarciaca.nav4android.database.dao

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.github.jimenezgarciaca.nav4android.model.Download

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download WHERE download_state = 1 ORDER BY IFNULL(NULLIF(album_artist, ''), album), album, album_id, disc_number, track ASC")
    fun getAll(): LiveData<List<Download>>

    @Query("SELECT * FROM download WHERE download_state = 1 ORDER BY IFNULL(NULLIF(album_artist, ''), album), album, album_id, disc_number, track ASC")
    fun getAllSync(): List<Download>

    @Query("SELECT * FROM download WHERE id = :id")
    fun getOne(id: String?): Download?

    @Query("SELECT * FROM download WHERE download_state = 0")
    fun getFailedSync(): List<Download>

    @Query("SELECT COUNT(*) FROM download WHERE download_state = 1")
    fun countDownloaded(): Int

    // Otra canción con el mismo fichero: dos canciones con el mismo "artista - título (álbum)".
    @Query("SELECT COUNT(*) FROM download WHERE download_uri = :uri AND id <> :id")
    fun countOthersWithUri(uri: String?, id: String?): Int

    @Query("SELECT DISTINCT album_id FROM download WHERE NULLIF(album_artist, '') IS NULL AND NULLIF(album_id, '') IS NOT NULL AND download_state = 1")
    fun getAlbumIdsWithoutAlbumArtist(): List<String>

    @Query("SELECT COUNT(*) FROM download WHERE album_id = :albumId AND NULLIF(album_artist, '') IS NULL AND NULLIF(album, '') <> :albumTitle AND download_state = 1")
    fun countUnfilledUnderAnotherTitle(albumId: String?, albumTitle: String?): Int

    // No download_state here on purpose. A song still downloading has no album artist yet, and
    // skipping it would leave it to finish later and sort away from its own album.
    @Query("UPDATE download SET album_artist = :albumArtist WHERE album_id = :albumId AND album = :albumTitle AND NULLIF(album_artist, '') IS NULL")
    fun setAlbumArtist(albumId: String?, albumTitle: String?, albumArtist: String?): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(download: Download)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertAllKeepingExisting(downloads: List<Download>)

    @Query("SELECT COUNT(*) FROM download WHERE id = :id AND download_state = 1")
    fun countCompleted(id: String?): Int

    // Una fila completa no se pisa: volver a pedir una descarga la dejaba en estado 0, fuera de
    // Descargas y sin su lista.
    @Transaction
    fun insertKeepingCompleted(download: Download) {
        if (countCompleted(download.id) == 0) insert(download)
    }

    @Query("UPDATE download SET playlist_id = :playlistId, playlist_name = :playlistName WHERE id = :id AND playlist_id IS NULL")
    fun setPlaylistIfMissing(id: String?, playlistId: String?, playlistName: String?)

    @Query("UPDATE download SET download_state = 1 WHERE id = :id")
    fun update(id: String?)

    @Query("DELETE FROM download WHERE id = :id")
    fun delete(id: String?)

    @Query("DELETE FROM download WHERE id = :id AND download_state = 0")
    fun deleteFailed(id: String?)

    @Query("DELETE FROM download WHERE id IN (:ids)")
    fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM download")
    fun deleteAll()

    // Las filas de la carpeta propia apuntan a content://; el resto son del gestor de descargas.
    @Query("DELETE FROM download WHERE download_uri IS NULL OR download_uri NOT LIKE 'content:%'")
    fun deleteInternal()

    @Query("DELETE FROM download WHERE id = :id AND (download_uri IS NULL OR download_uri NOT LIKE 'content:%')")
    fun deleteInternalById(id: String?)
}
