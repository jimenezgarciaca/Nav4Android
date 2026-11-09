package com.eddyizm.tempus.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.eddyizm.tempus.interfaces.StarCallback;
import com.eddyizm.tempus.model.Favorite;
import com.eddyizm.tempus.repository.AlbumRepository;
import com.eddyizm.tempus.repository.FavoriteRepository;
import com.eddyizm.tempus.subsonic.models.AlbumID3;
import com.eddyizm.tempus.util.Preferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

/**
 * Datos del inicio al estilo Spotify (fase 5): accesos rápidos (escuchados hace poco), añadidos
 * recientemente, más escuchados y álbumes al azar. Son cuatro peticiones getAlbumList2; el inicio
 * anterior hacía más de una docena.
 *
 * Cada lista empieza en null ("cargando") y recibe una respuesta por carga: la lista nueva o, si la
 * petición falla, lo que había (vacía si no había nada). Así la pantalla no pinta secciones vacías.
 */
public class HomeViewModel extends AndroidViewModel {
    public static final int QUICK_ACCESS_ALBUMS = 7;
    public static final int SECTION_SIZE = 20;

    private final AlbumRepository albumRepository = new AlbumRepository();
    private final FavoriteRepository favoriteRepository = new FavoriteRepository();

    private final MutableLiveData<List<AlbumID3>> recentAlbums = new MutableLiveData<>(null);
    private final MutableLiveData<List<AlbumID3>> newestAlbums = new MutableLiveData<>(null);
    private final MutableLiveData<List<AlbumID3>> frequentAlbums = new MutableLiveData<>(null);
    private final MutableLiveData<List<AlbumID3>> randomAlbums = new MutableLiveData<>(null);

    private boolean loaded = false;
    @Nullable
    private String loadedMusicFolderId;
    // Las respuestas de una carga anterior (otra biblioteca, o antes de refrescar) se descartan.
    private int generation = 0;

    public HomeViewModel(@NonNull Application application) {
        super(application);
        setOfflineFavorite();
    }

    public LiveData<List<AlbumID3>> getRecentAlbums() {
        return recentAlbums;
    }

    public LiveData<List<AlbumID3>> getNewestAlbums() {
        return newestAlbums;
    }

    public LiveData<List<AlbumID3>> getFrequentAlbums() {
        return frequentAlbums;
    }

    public LiveData<List<AlbumID3>> getRandomAlbums() {
        return randomAlbums;
    }

    /** Carga si no se ha cargado aún o si ha cambiado la biblioteca activa. */
    public void loadIfNeeded() {
        if (loaded && Objects.equals(loadedMusicFolderId, Preferences.getActiveMusicFolderId())) return;
        if (loaded) {
            // Otra biblioteca: lo de la anterior no debe seguir en pantalla si una petición falla.
            recentAlbums.setValue(null);
            newestAlbums.setValue(null);
            frequentAlbums.setValue(null);
            randomAlbums.setValue(null);
        }
        refresh();
    }

    public void refresh() {
        loaded = true;
        loadedMusicFolderId = Preferences.getActiveMusicFolderId();
        int current = ++generation;
        fetch("recent", QUICK_ACCESS_ALBUMS, recentAlbums, current);
        fetch("newest", SECTION_SIZE, newestAlbums, current);
        fetch("frequent", SECTION_SIZE, frequentAlbums, current);
        fetch("random", SECTION_SIZE, randomAlbums, current);
    }

    private void fetch(String type, int size, MutableLiveData<List<AlbumID3>> target, int requestGeneration) {
        albumRepository.fetchAlbumList(type, size, albums -> {
            if (requestGeneration != generation) return;
            // Siempre se emite algo, también si falla (lo que había, o vacío): así la pantalla
            // sabe que la carga terminó y puede parar el indicador de refresco.
            if (albums != null) {
                target.setValue(albums);
            } else {
                List<AlbumID3> previous = target.getValue();
                target.setValue(previous != null ? previous : Collections.emptyList());
            }
        });
    }

    public void setOfflineFavorite() {
        ArrayList<Favorite> favorites = getFavorites();
        ArrayList<Favorite> favoritesToSave = getFavoritesToSave(favorites);
        ArrayList<Favorite> favoritesToDelete = getFavoritesToDelete(favorites, favoritesToSave);

        manageFavoriteToSave(favoritesToSave);
        manageFavoriteToDelete(favoritesToDelete);
    }

    private ArrayList<Favorite> getFavorites() {
        return new ArrayList<>(favoriteRepository.getFavorites());
    }

    private ArrayList<Favorite> getFavoritesToSave(ArrayList<Favorite> favorites) {
        HashMap<String, Favorite> filteredMap = new HashMap<>();

        for (Favorite favorite : favorites) {
            String key = favorite.toString();

            if (!filteredMap.containsKey(key) || favorite.getTimestamp() > filteredMap.get(key).getTimestamp()) {
                filteredMap.put(key, favorite);
            }
        }

        return new ArrayList<>(filteredMap.values());
    }

    private ArrayList<Favorite> getFavoritesToDelete(ArrayList<Favorite> favorites, ArrayList<Favorite> favoritesToSave) {
        ArrayList<Favorite> favoritesToDelete = new ArrayList<>();

        for (Favorite favorite : favorites) {
            if (!favoritesToSave.contains(favorite)) {
                favoritesToDelete.add(favorite);
            }
        }

        return favoritesToDelete;
    }

    private void manageFavoriteToSave(ArrayList<Favorite> favoritesToSave) {
        for (Favorite favorite : favoritesToSave) {
            if (favorite.getToStar()) {
                favoriteToStar(favorite);
            } else {
                favoriteToUnstar(favorite);
            }
        }
    }

    private void manageFavoriteToDelete(ArrayList<Favorite> favoritesToDelete) {
        for (Favorite favorite : favoritesToDelete) {
            favoriteRepository.delete(favorite);
        }
    }

    private StarCallback dropWhenAnswered(Favorite favorite) {
        return new StarCallback() {
            @Override
            public void onSuccess() {
                favoriteRepository.delete(favorite);
            }

            @Override
            public void onRefused() {
                favoriteRepository.delete(favorite);
            }
        };
    }

    private void favoriteToStar(Favorite favorite) {
        if (favorite.getSongId() != null) {
            favoriteRepository.star(favorite.getSongId(), null, null, dropWhenAnswered(favorite));
        } else if (favorite.getAlbumId() != null) {
            favoriteRepository.star(null, favorite.getAlbumId(), null, dropWhenAnswered(favorite));
        } else if (favorite.getArtistId() != null) {
            favoriteRepository.star(null, null, favorite.getArtistId(), dropWhenAnswered(favorite));
        }
    }

    private void favoriteToUnstar(Favorite favorite) {
        if (favorite.getSongId() != null) {
            favoriteRepository.unstar(favorite.getSongId(), null, null, dropWhenAnswered(favorite));
        } else if (favorite.getAlbumId() != null) {
            favoriteRepository.unstar(null, favorite.getAlbumId(), null, dropWhenAnswered(favorite));
        } else if (favorite.getArtistId() != null) {
            favoriteRepository.unstar(null, null, favorite.getArtistId(), dropWhenAnswered(favorite));
        }
    }
}
