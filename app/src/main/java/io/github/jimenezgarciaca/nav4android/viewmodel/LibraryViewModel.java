package io.github.jimenezgarciaca.nav4android.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import io.github.jimenezgarciaca.nav4android.repository.DirectoryRepository;
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository;
import io.github.jimenezgarciaca.nav4android.subsonic.models.MusicFolder;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist;

import java.util.List;

public class LibraryViewModel extends AndroidViewModel {
    private static final String TAG = "LibraryViewModel";

    private final DirectoryRepository directoryRepository;
    private final PlaylistRepository playlistRepository;

    private final MutableLiveData<List<MusicFolder>> musicFolders = new MutableLiveData<>(null);
    private final MutableLiveData<List<Playlist>> allPlaylists = new MutableLiveData<>(null);

    public LibraryViewModel(@NonNull Application application) {
        super(application);

        directoryRepository = new DirectoryRepository();
        playlistRepository = new PlaylistRepository();
    }

    public LiveData<List<MusicFolder>> getMusicFolders(LifecycleOwner owner) {
        if (musicFolders.getValue() == null) {
            directoryRepository.getMusicFolders().observe(owner, musicFolders::postValue);
        }

        return musicFolders;
    }

    /** Todas las playlists, ordenadas por nombre. Se cargan con refreshAllPlaylists (al mostrar la Biblioteca). */
    public LiveData<List<Playlist>> getAllPlaylists() {
        return allPlaylists;
    }

    public void refreshAllPlaylists(LifecycleOwner owner) {
        playlistRepository.getPlaylists(false, -1).observe(owner, playlists -> {
            if (playlists == null) return;
            List<Playlist> sorted = new java.util.ArrayList<>(playlists);
            java.text.Collator collator = java.text.Collator.getInstance();
            collator.setStrength(java.text.Collator.PRIMARY);
            sorted.sort((a, b) -> collator.compare(
                    a.getName() != null ? a.getName() : "",
                    b.getName() != null ? b.getName() : ""));
            allPlaylists.postValue(sorted);
        });
    }
}
