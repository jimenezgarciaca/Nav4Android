package io.github.jimenezgarciaca.nav4android.util

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LiveDataUtilsTest {

    @get:Rule
    val rule = InstantTaskExecutorRule()

    private class TestLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this).apply { handleLifecycleEvent(Lifecycle.Event.ON_RESUME) }
        override val lifecycle: Lifecycle get() = registry
    }

    private fun repoWith(live: MutableLiveData<List<Child>?>) = object : PlaylistRepository() {
        override fun getPlaylistSongs(id: String?): MutableLiveData<List<Child>?> = live
    }

    @Test
    fun observePlaylistSongsOnce_invokesActionExactlyOnce() {
        val live = MutableLiveData<List<Child>?>()
        var called = 0

        LiveDataUtils.observePlaylistSongsOnce(repoWith(live), TestLifecycleOwner(), "pl1") { called++ }

        // Primera publicación: la acción se ejecuta una vez.
        live.value = listOf(Child("1"))
        assertEquals(1, called)

        // Segunda: el observador ya se ha quitado.
        live.value = listOf(Child("2"))
        assertEquals(1, called)
    }

    @Test
    fun observePlaylistSongsOnce_emptyFirstPublishSkipsActionAndRemovesObserver() {
        val live = MutableLiveData<List<Child>?>()
        var called = 0

        LiveDataUtils.observePlaylistSongsOnce(repoWith(live), TestLifecycleOwner(), "pl1") { called++ }

        live.value = emptyList()
        assertEquals(0, called)

        live.value = listOf(Child("1"))
        assertEquals(0, called)
    }
}
