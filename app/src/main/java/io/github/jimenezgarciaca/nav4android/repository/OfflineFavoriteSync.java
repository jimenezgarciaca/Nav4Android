package io.github.jimenezgarciaca.nav4android.repository;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.util.Log;

import androidx.annotation.NonNull;

import io.github.jimenezgarciaca.nav4android.database.AppDatabase;
import io.github.jimenezgarciaca.nav4android.interfaces.StarCallback;
import io.github.jimenezgarciaca.nav4android.model.Favorite;
import io.github.jimenezgarciaca.nav4android.util.Preferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Envía al servidor los favoritos marcados sin conexión. Antes solo se enviaban al crear el inicio y
 * leyendo la tabla en el hilo principal; ahora también cada vez que vuelve la red, y en segundo plano.
 * Repetir un envío no hace daño: marcar o desmarcar dos veces deja lo mismo en el servidor.
 */
public final class OfflineFavoriteSync {
    private static final String TAG = "OfflineFavoriteSync";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean listening = new AtomicBoolean(false);

    private OfflineFavoriteSync() {
    }

    /** Envía lo pendiente y, la primera vez, se queda atento a la vuelta de la red. */
    public static void start(Context context) {
        // Al registrarse, onAvailable llega enseguida si ya hay red: ese es el primer envío.
        if (listening.compareAndSet(false, true) && listen(context.getApplicationContext())) return;
        syncAsync();
    }

    private static boolean listen(Context context) {
        ConnectivityManager connectivityManager = context.getSystemService(ConnectivityManager.class);
        if (connectivityManager == null) return false;
        try {
            connectivityManager.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    syncAsync();
                }
            });
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not listen for the network", e);
            return false;
        }
    }

    public static void syncAsync() {
        EXECUTOR.execute(() -> {
            try {
                sync();
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not send the offline favorites", e);
            }
        });
    }

    private static void sync() {
        if (Preferences.getPassword() == null && (Preferences.getToken() == null || Preferences.getSalt() == null)) return;

        List<Favorite> favorites = AppDatabase.getInstance().favoriteDao().getAll();
        if (favorites == null || favorites.isEmpty()) return;

        FavoriteRepository favoriteRepository = new FavoriteRepository();

        // Por elemento vale la última decisión; las anteriores sobran.
        Map<String, Favorite> latest = new HashMap<>();
        for (Favorite favorite : favorites) {
            Favorite current = latest.get(favorite.toString());
            if (current == null || favorite.getTimestamp() > current.getTimestamp()) {
                latest.put(favorite.toString(), favorite);
            }
        }

        List<Favorite> superseded = new ArrayList<>(favorites);
        superseded.removeAll(latest.values());
        for (Favorite favorite : superseded) {
            favoriteRepository.delete(favorite);
        }

        for (Favorite favorite : latest.values()) {
            send(favoriteRepository, favorite);
        }
    }

    private static void send(FavoriteRepository favoriteRepository, Favorite favorite) {
        // Se borra cuando el servidor contesta; si no hay respuesta se queda para la próxima vez.
        StarCallback dropWhenAnswered = new StarCallback() {
            @Override
            public void onSuccess() {
                favoriteRepository.delete(favorite);
            }

            @Override
            public void onRefused() {
                favoriteRepository.delete(favorite);
            }
        };

        String songId = favorite.getSongId();
        String albumId = songId == null ? favorite.getAlbumId() : null;
        String artistId = songId == null && albumId == null ? favorite.getArtistId() : null;
        if (songId == null && albumId == null && artistId == null) return;

        if (favorite.getToStar()) {
            favoriteRepository.star(songId, albumId, artistId, dropWhenAnswered);
        } else {
            favoriteRepository.unstar(songId, albumId, artistId, dropWhenAnswered);
        }
    }
}
