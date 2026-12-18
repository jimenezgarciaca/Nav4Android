package io.github.jimenezgarciaca.nav4android.repository

import androidx.lifecycle.LiveData
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.Chronology

class ChronologyRepository {
    private val chronologyDao = AppDatabase.getInstance().chronologyDao()

    fun getChronology(server: String?, start: Long, end: Long): LiveData<List<Chronology>> =
        chronologyDao.getAllFrom(start, end, server)

    fun insert(item: Chronology) {
        Thread { chronologyDao.insert(item) }.start()
    }
}
