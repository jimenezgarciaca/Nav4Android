package io.github.jimenezgarciaca.nav4android.repository

import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.interfaces.StarCallback
import io.github.jimenezgarciaca.nav4android.model.Favorite
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.ResponseStatus
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

class FavoriteRepository {
    private val favoriteDao = AppDatabase.getInstance().favoriteDao()

    fun star(id: String?, albumId: String?, artistId: String?, starCallback: StarCallback) {
        val record = remember(id, albumId, artistId, true)
        App.getSubsonicClientInstance(false)
            .mediaAnnotationClient
            .star(id, albumId, artistId)
            .enqueue(AnnotationCallback(record, starCallback))
    }

    fun unstar(id: String?, albumId: String?, artistId: String?, starCallback: StarCallback) {
        val record = remember(id, albumId, artistId, false)
        App.getSubsonicClientInstance(false)
            .mediaAnnotationClient
            .unstar(id, albumId, artistId)
            .enqueue(AnnotationCallback(record, starCallback))
    }

    private class AnnotationCallback(
        private val record: FavoriteRegistry.Record?,
        private val starCallback: StarCallback,
    ) : Callback<ApiResponse> {
        override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
            if (response.isSuccessful && !serverRefused(response)) {
                FavoriteRegistry.accept(record)
                starCallback.onSuccess()
            } else if (serverRefused(response)) {
                FavoriteRegistry.strike(record)
                starCallback.onRefused()
            } else {
                retryOrWithdraw(record, starCallback)
            }
        }

        override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
            retryOrWithdraw(record, starCallback)
        }
    }

    fun getFavorites(): List<Favorite> {
        var favorites: List<Favorite> = emptyList()
        val thread = Thread { favorites = favoriteDao.getAll() }
        thread.start()
        try {
            thread.join()
        } catch (e: InterruptedException) {
            e.printStackTrace()
        }
        return favorites
    }

    fun starLater(id: String?, albumId: String?, artistId: String?, toStar: Boolean) {
        FavoriteRegistry.supersede(FavoriteRegistry.Kind.SONG, id, toStar)
        FavoriteRegistry.supersede(FavoriteRegistry.Kind.ALBUM, albumId, toStar)
        FavoriteRegistry.supersede(FavoriteRegistry.Kind.ARTIST, artistId, toStar)
        remember(id, albumId, artistId, toStar)
        val queuedAt = nextQueueTimestamp()
        val favorite = Favorite(queuedAt, id, albumId, artistId, toStar)
        Thread { favoriteDao.insert(favorite) }.start()
    }

    fun delete(favorite: Favorite) {
        Thread { favoriteDao.delete(favorite) }.start()
    }

    private companion object {
        // Timestamps are the queue table's key, so two rows in one millisecond would silently drop
        // the second.
        var lastQueuedAt = 0L

        @Synchronized
        fun nextQueueTimestamp(): Long {
            lastQueuedAt = maxOf(System.currentTimeMillis(), lastQueuedAt + 1)
            return lastQueuedAt
        }

        // Exactly one of the three ids is set on any call, so the caller's intent is recorded against
        // whichever one that is, under the kind that id belongs to.
        fun remember(id: String?, albumId: String?, artistId: String?, isStarred: Boolean): FavoriteRegistry.Record? {
            val song = FavoriteRegistry.set(FavoriteRegistry.Kind.SONG, id, isStarred)
            val album = FavoriteRegistry.set(FavoriteRegistry.Kind.ALBUM, albumId, isStarred)
            val artist = FavoriteRegistry.set(FavoriteRegistry.Kind.ARTIST, artistId, isStarred)
            return song ?: album ?: artist
        }

        // A non 2xx lands here too, since a proxy's 401 or 429 is answered by trying again later, not
        // by dropping the decision.
        fun retryOrWithdraw(record: FavoriteRegistry.Record?, starCallback: StarCallback) {
            if (FavoriteRegistry.isCurrent(record)) starCallback.onError() else FavoriteRegistry.withdraw(record)
        }

        // Subsonic reports a refusal as a 200 whose body says failed, so the status line alone cannot
        // tell a stored star from a rejected one.
        fun serverRefused(response: Response<ApiResponse>): Boolean =
            ResponseStatus.FAILED == response.body()?.subsonicResponse?.status
    }
}
