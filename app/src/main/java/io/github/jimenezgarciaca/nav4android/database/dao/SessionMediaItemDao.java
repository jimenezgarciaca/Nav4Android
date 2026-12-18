package io.github.jimenezgarciaca.nav4android.database.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import io.github.jimenezgarciaca.nav4android.model.SessionMediaItem;

import java.util.List;

@Dao
public interface SessionMediaItemDao {
    // Una canción puede estar en varias listas mostradas: vale la de la lista más reciente.
    @Query("SELECT * FROM session_media_item WHERE id = :id ORDER BY timestamp DESC LIMIT 1")
    SessionMediaItem get(String id);

    // En el orden en que se insertaron, que es el de la lista.
    @Query("SELECT * FROM session_media_item WHERE timestamp = :timestamp ORDER BY `index`")
    List<SessionMediaItem> get(long timestamp);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insert(SessionMediaItem sessionMediaItem);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insertAll(List<SessionMediaItem> sessionMediaItems);

    @Query("DELETE FROM session_media_item")
    void deleteAll();
}
