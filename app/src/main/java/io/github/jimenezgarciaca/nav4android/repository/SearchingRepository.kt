package io.github.jimenezgarciaca.nav4android.repository

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.MutableLiveData
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.RecentSearch
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.subsonic.models.PlaylistWithSongs
import io.github.jimenezgarciaca.nav4android.subsonic.models.SearchResult3
import io.github.jimenezgarciaca.nav4android.ui.fragment.SearchFragment
import io.github.jimenezgarciaca.nav4android.util.Preferences
import java.io.IOException
import java.util.concurrent.Executors

class SearchingRepository {
    private val recentSearchDao = AppDatabase.getInstance().recentSearchDao()
    private val searchingClient get() = App.getSubsonicClientInstance(false).searchingClient

    @UnstableApi
    fun search3(sf: SearchFragment, query: String?): MutableLiveData<SearchResult3> {
        val result = MutableLiveData<SearchResult3>()

        // Todas las canciones que coinciden, por páginas, para la fila "Todas las canciones".
        SEARCH_EXECUTOR.execute {
            val allSongs = ArrayList<Child>()
            var offset = 0
            var hasMore = true
            while (hasMore) {
                hasMore = try {
                    val response = searchingClient.search3(query, PAGE, offset, 0, 0, 0, 0).execute()
                    val songs = if (response.isSuccessful) response.body()?.subsonicResponse?.searchResult3?.songs else null
                    if (!songs.isNullOrEmpty()) {
                        allSongs.addAll(songs)
                        offset += songs.size
                        songs.size == PAGE
                    } else {
                        false
                    }
                } catch (e: IOException) {
                    Log.w(TAG, "Búsqueda de canciones interrumpida")
                    false
                }
            }
            val pws = PlaylistWithSongs("allsongs", allSongs)
            pws.songCount = allSongs.size
            pws.duration = allSongs.sumOf { it.duration?.toLong() ?: 0L }
            val lpws: List<Playlist> = listOf(pws)

            Handler(Looper.getMainLooper()).post {
                val view = sf.view
                if (view != null && sf.isAdded) {
                    pws.name = view.context.getString(R.string.search_all_songs, allSongs.size.toString())
                    sf.updateUI(lpws)
                }
            }
        }

        searchingClient.search3(query, 20, 0, 20, 0, 20, 0).enqueueSubsonic { response ->
            if (response != null) result.value = response.searchResult3
        }

        return result
    }

    fun getSuggestions(query: String?): MutableLiveData<List<String>> {
        val suggestions = MutableLiveData<List<String>>()
        searchingClient.search3(query, 5, 0, 5, 0, 5, 0).enqueueSubsonic { response ->
            val found = response?.searchResult3 ?: return@enqueueSubsonic
            val names = ArrayList<String?>()
            found.artists?.forEach { names.add(it.name) }
            found.albums?.forEach { names.add(it.name) }
            found.songs?.forEach { names.add(it.title) }
            @Suppress("UNCHECKED_CAST")
            suggestions.value = LinkedHashSet(names).toList() as List<String>
        }
        return suggestions
    }

    fun insert(recentSearch: RecentSearch) {
        Thread { recentSearchDao.insert(recentSearch) }.start()
    }

    fun delete(recentSearch: RecentSearch) {
        Thread { recentSearchDao.delete(recentSearch) }.start()
    }

    fun getRecentSearchSuggestion(): List<String> = readBlocking(emptyList()) {
        if (Preferences.isSearchSortingChronologicallyEnabled()) recentSearchDao.getRecent() else recentSearchDao.getAlpha()
    }

    private companion object {
        const val TAG = "SearchingRepository"
        const val PAGE = 1000

        // Antes se creaba un ejecutor por búsqueda y nunca se cerraba.
        val SEARCH_EXECUTOR = Executors.newSingleThreadExecutor()
    }
}
