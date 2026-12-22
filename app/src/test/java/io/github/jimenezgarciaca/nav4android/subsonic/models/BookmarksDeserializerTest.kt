package io.github.jimenezgarciaca.nav4android.subsonic.models

import com.google.gson.GsonBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookmarksDeserializerTest {

    private val gson = GsonBuilder().registerTypeAdapter(Bookmarks::class.java, BookmarksDeserializer()).create()

    @Test
    fun parsesArrayOfBookmarks() {
        val json = """{"bookmark":[{"position":1000,"entry":{"id":"1","title":"A"}},{"position":2000,"entry":{"id":"2","title":"B"}}]}"""
        val bookmarks = gson.fromJson(json, Bookmarks::class.java).bookmarks!!

        assertEquals(2, bookmarks.size)
        assertEquals(1000L, bookmarks[0].position)
        assertEquals("1", bookmarks[0].entry!!.id)
        assertEquals(2000L, bookmarks[1].position)
    }

    @Test
    fun parsesSingleBookmarkObject() {
        // Navidrome devuelve un solo marcador como objeto, no como lista (navidrome#1099).
        val json = """{"bookmark":{"position":5000,"entry":{"id":"9","title":"C"}}}"""
        val bookmarks = gson.fromJson(json, Bookmarks::class.java).bookmarks!!

        assertEquals(1, bookmarks.size)
        assertEquals(5000L, bookmarks[0].position)
        assertEquals("9", bookmarks[0].entry!!.id)
    }

    @Test
    fun missingBookmarkYieldsNull() {
        assertNull(gson.fromJson("{}", Bookmarks::class.java).bookmarks)
    }
}
