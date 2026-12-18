package io.github.jimenezgarciaca.nav4android.database.dao

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.jimenezgarciaca.nav4android.model.Server

@Dao
interface ServerDao {
    @Query("SELECT * FROM server")
    fun getAll(): LiveData<List<Server>>

    @Query("SELECT * FROM server")
    fun getAllSync(): List<Server>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(server: Server)

    @Update
    fun update(server: Server)

    @Delete
    fun delete(server: Server)
}
