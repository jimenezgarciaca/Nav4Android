package io.github.jimenezgarciaca.nav4android.util

import io.github.jimenezgarciaca.nav4android.subsonic.models.MusicFolder

object MusicFolderUtil {
    /**
     * The name to show for the library currently in force, or null when nothing is filtered and the
     * caller should name every library instead.
     *
     * A stored id with no match in the list is returned as itself. The request layer is still
     * sending that id, so naming it is true, where saying every library would not be.
     */
    @JvmStatic
    fun resolveMusicFolderName(musicFolders: List<MusicFolder>?, activeMusicFolderId: String?): String? {
        if (activeMusicFolderId == null) return null
        if (musicFolders == null) return activeMusicFolderId
        for (musicFolder in musicFolders) {
            if (activeMusicFolderId == musicFolder.id) {
                return musicFolder.name ?: musicFolder.id
            }
        }
        return activeMusicFolderId
    }
}
