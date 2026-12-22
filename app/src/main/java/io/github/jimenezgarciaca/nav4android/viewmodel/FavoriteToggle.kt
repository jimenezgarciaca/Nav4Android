package io.github.jimenezgarciaca.nav4android.viewmodel

import io.github.jimenezgarciaca.nav4android.interfaces.StarCallback
import io.github.jimenezgarciaca.nav4android.repository.FavoriteRepository
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import io.github.jimenezgarciaca.nav4android.util.NetworkUtil

/**
 * Cambia el favorito de una canción, álbum o artista: sin red queda pendiente; con red se pide al
 * servidor y, si falla, queda pendiente. Devuelve si queda marcado. Antes estaba repetido en tres
 * ViewModel.
 */
internal object FavoriteToggle {
    fun toggle(repository: FavoriteRepository, kind: FavoriteRegistry.Kind, id: String?, starredNow: Boolean): Boolean {
        val songId = id.takeIf { kind == FavoriteRegistry.Kind.SONG }
        val albumId = id.takeIf { kind == FavoriteRegistry.Kind.ALBUM }
        val artistId = id.takeIf { kind == FavoriteRegistry.Kind.ARTIST }
        val star = !FavoriteRegistry.resolve(kind, id, starredNow)
        if (NetworkUtil.isOffline()) {
            repository.starLater(songId, albumId, artistId, star)
        } else {
            val fallback = object : StarCallback {
                override fun onError() = repository.starLater(songId, albumId, artistId, star)
            }
            if (star) repository.star(songId, albumId, artistId, fallback)
            else repository.unstar(songId, albumId, artistId, fallback)
        }
        return star
    }
}
