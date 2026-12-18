package io.github.jimenezgarciaca.nav4android.repository

import androidx.lifecycle.LiveData
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.Server

class ServerRepository {
    private val serverDao = AppDatabase.getInstance().serverDao()

    fun getLiveServer(): LiveData<List<Server>> = serverDao.getAll()

    fun insert(server: Server) {
        Thread { serverDao.insert(server) }.start()
    }

    fun update(server: Server) {
        Thread { serverDao.update(server) }.start()
    }

    fun delete(server: Server) {
        Thread { serverDao.delete(server) }.start()
    }
}
