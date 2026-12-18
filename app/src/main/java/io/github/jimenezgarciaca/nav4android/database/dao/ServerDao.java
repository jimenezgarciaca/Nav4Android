package io.github.jimenezgarciaca.nav4android.database.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import io.github.jimenezgarciaca.nav4android.model.Server;

import java.util.List;

@Dao
public interface ServerDao {
    @Query("SELECT * FROM server")
    LiveData<List<Server>> getAll();

    @Query("SELECT * FROM server")
    List<Server> getAllSync();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(Server server);

    @Update
    void update(Server server);

    @Delete
    void delete(Server server);
}