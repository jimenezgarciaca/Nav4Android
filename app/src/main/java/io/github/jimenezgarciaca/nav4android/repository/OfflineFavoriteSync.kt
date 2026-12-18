package io.github.jimenezgarciaca.nav4android.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.interfaces.StarCallback
import io.github.jimenezgarciaca.nav4android.model.Favorite
import io.github.jimenezgarciaca.nav4android.util.Preferences
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Envía al servidor los favoritos marcados sin conexión. Antes solo se enviaban al crear el inicio y
 * leyendo la tabla en el hilo principal; ahora también cada vez que vuelve la red, y en segundo plano.
 * Repetir un envío no hace daño: marcar o desmarcar dos veces deja lo mismo en el servidor.
 */
object OfflineFavoriteSync {
    private const val TAG = "OfflineFavoriteSync"

    private val EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor()
    private val listening = AtomicBoolean(false)

    /** Envía lo pendiente y, la primera vez, se queda atento a la vuelta de la red. */
    @JvmStatic
    fun start(context: Context) {
        // Al registrarse, onAvailable llega enseguida si ya hay red: ese es el primer envío.
        if (listening.compareAndSet(false, true) && listen(context.applicationContext)) return
        syncAsync()
    }

    private fun listen(context: Context): Boolean {
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return try {
            connectivityManager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    syncAsync()
                }
            })
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not listen for the network", e)
            false
        }
    }

    @JvmStatic
    fun syncAsync() {
        EXECUTOR.execute {
            try {
                sync()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not send the offline favorites", e)
            }
        }
    }

    private fun sync() {
        if (Preferences.getPassword() == null && (Preferences.getToken() == null || Preferences.getSalt() == null)) return

        val favorites = AppDatabase.getInstance().favoriteDao().getAll()
        if (favorites.isEmpty()) return

        val favoriteRepository = FavoriteRepository()

        // Por elemento vale la última decisión; las anteriores sobran.
        val latest = HashMap<String, Favorite>()
        for (favorite in favorites) {
            val current = latest[favorite.toString()]
            if (current == null || favorite.timestamp > current.timestamp) {
                latest[favorite.toString()] = favorite
            }
        }

        val superseded = ArrayList(favorites)
        superseded.removeAll(latest.values.toSet())
        for (favorite in superseded) favoriteRepository.delete(favorite)

        for (favorite in latest.values) send(favoriteRepository, favorite)
    }

    private fun send(favoriteRepository: FavoriteRepository, favorite: Favorite) {
        // Se borra cuando el servidor contesta; si no hay respuesta se queda para la próxima vez.
        val dropWhenAnswered = object : StarCallback {
            override fun onSuccess() {
                favoriteRepository.delete(favorite)
            }

            override fun onRefused() {
                favoriteRepository.delete(favorite)
            }
        }

        val songId = favorite.songId
        val albumId = if (songId == null) favorite.albumId else null
        val artistId = if (songId == null && albumId == null) favorite.artistId else null
        if (songId == null && albumId == null && artistId == null) return

        if (favorite.toStar) {
            favoriteRepository.star(songId, albumId, artistId, dropWhenAnswered)
        } else {
            favoriteRepository.unstar(songId, albumId, artistId, dropWhenAnswered)
        }
    }
}
