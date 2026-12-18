package io.github.jimenezgarciaca.nav4android.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import io.github.jimenezgarciaca.nav4android.repository.AlbumRepository;
import io.github.jimenezgarciaca.nav4android.repository.OfflineFavoriteSync;
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3;
import io.github.jimenezgarciaca.nav4android.util.Preferences;

import java.util.Collections;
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
        OfflineFavoriteSync.start(application);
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
}
