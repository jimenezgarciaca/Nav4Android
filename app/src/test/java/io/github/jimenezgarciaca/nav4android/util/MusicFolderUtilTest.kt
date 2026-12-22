package io.github.jimenezgarciaca.nav4android.util

import io.github.jimenezgarciaca.nav4android.subsonic.models.MusicFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicFolderUtilTest {
    private val twoLibraries = listOf(MusicFolder("1", "Music Library"), MusicFolder("2", "Test Library"))

    @Test
    fun noSelectionMeansEveryLibrary() {
        assertNull(MusicFolderUtil.resolveMusicFolderName(twoLibraries, null))
    }

    @Test
    fun selectedLibraryIsNamed() {
        assertEquals("Test Library", MusicFolderUtil.resolveMusicFolderName(twoLibraries, "2"))
    }

    @Test
    fun libraryWithNoNameFallsBackToItsId() {
        assertEquals("7", MusicFolderUtil.resolveMusicFolderName(listOf(MusicFolder("7", null)), "7"))
    }

    @Test
    fun staleSelectionIsNamedNotReportedAsEveryLibrary() {
        assertEquals("99", MusicFolderUtil.resolveMusicFolderName(twoLibraries, "99"))
    }

    @Test
    fun selectionSurvivesAnAbsentFolderList() {
        assertEquals("2", MusicFolderUtil.resolveMusicFolderName(null, "2"))
    }

    @Test
    fun noSelectionAndNoFolderListMeansEveryLibrary() {
        assertNull(MusicFolderUtil.resolveMusicFolderName(null, null))
    }
}
