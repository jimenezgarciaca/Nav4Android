package io.github.jimenezgarciaca.nav4android.repository

import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.RecentSearch
import io.github.jimenezgarciaca.nav4android.subsonic.models.SearchResult3
import io.github.jimenezgarciaca.nav4android.util.Preferences
import java.util.concurrent.Executors

class SearchingRepository {
    private val recentSearchDao = AppDatabase.getInstance().recentSearchDao()
    private val searchingClient get() = App.getSubsonicClientInstance(false).searchingClient

    /** Hasta 20 artistas, 20 álbumes y 50 pistas. Con fallo de red llega null. */
    fun search(query: String, onResult: (SearchResult3?) -> Unit) {
        searchingClient.search3(query, SONGS, 0, ALBUMS, 0, ARTISTS, 0)
            .enqueueSubsonic(onFailure = { onResult(null) }) { response -> onResult(response?.searchResult3) }
    }

    fun insert(recentSearch: RecentSearch) {
        DB_EXECUTOR.execute { recentSearchDao.insert(recentSearch) }
    }

    fun delete(recentSearch: RecentSearch) {
        DB_EXECUTOR.execute { recentSearchDao.delete(recentSearch) }
    }

    /** Lee en el hilo de base de datos y entrega el resultado en ese mismo hilo. */
    fun loadRecent(onResult: (List<String>) -> Unit) {
        DB_EXECUTOR.execute {
            val list = runCatching {
                if (Preferences.isSearchSortingChronologicallyEnabled()) recentSearchDao.getRecent() else recentSearchDao.getAlpha()
            }.getOrNull().orEmpty().filterNotNull().filter { it.isNotBlank() }
            onResult(list)
        }
    }

    private companion object {
        const val SONGS = 50
        const val ALBUMS = 20
        const val ARTISTS = 20

        // Inserción, borrado y lectura en orden, en un único hilo.
        val DB_EXECUTOR = Executors.newSingleThreadExecutor()
    }
}
