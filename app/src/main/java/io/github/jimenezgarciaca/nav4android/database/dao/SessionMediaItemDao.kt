package io.github.jimenezgarciaca.nav4android.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.jimenezgarciaca.nav4android.model.SessionMediaItem

@Dao
interface SessionMediaItemDao {
    // Una canción puede estar en varias listas mostradas: vale la de la lista más reciente.
    @Query("SELECT * FROM session_media_item WHERE id = :id ORDER BY timestamp DESC LIMIT 1")
    fun get(id: String?): SessionMediaItem?

    // En el orden en que se insertaron, que es el de la lista.
    @Query("SELECT * FROM session_media_item WHERE timestamp = :timestamp ORDER BY `index`")
    fun get(timestamp: Long): List<SessionMediaItem>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(sessionMediaItem: SessionMediaItem)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertAll(sessionMediaItems: List<SessionMediaItem>)

    @Query("DELETE FROM session_media_item")
    fun deleteAll()
}
