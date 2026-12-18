package io.github.jimenezgarciaca.nav4android.util

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import java.util.function.Consumer

object LiveDataUtils {
    // Default convenience method that constructs a PlaylistRepository
    @JvmStatic
    fun observePlaylistSongsOnce(owner: LifecycleOwner, playlistId: String, action: Consumer<List<Child>>) {
        observePlaylistSongsOnce(PlaylistRepository(), owner, playlistId, action)
    }

    // Testable overload that accepts a PlaylistRepository instance
    @JvmStatic
    fun observePlaylistSongsOnce(
        repo: PlaylistRepository,
        owner: LifecycleOwner,
        playlistId: String,
        action: Consumer<List<Child>>,
    ) {
        val live: LiveData<List<Child>?> = repo.getPlaylistSongs(playlistId)
        val observer = object : Observer<List<Child>?> {
            override fun onChanged(value: List<Child>?) {
                // The songs live data has no initial value, so the first emission is the real
                // answer, and the observer is removed on it whatever the value.
                live.removeObserver(this)
                if (!value.isNullOrEmpty()) action.accept(value)
            }
        }
        live.observe(owner, observer)
    }
}
