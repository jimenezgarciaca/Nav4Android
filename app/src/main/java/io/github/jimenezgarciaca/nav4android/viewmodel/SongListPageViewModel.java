package io.github.jimenezgarciaca.nav4android.viewmodel;

import android.app.Application;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository;
import io.github.jimenezgarciaca.nav4android.repository.SongRepository;
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Genre;
import io.github.jimenezgarciaca.nav4android.util.Constants;

import java.util.ArrayList;
import java.util.List;

public class SongListPageViewModel extends AndroidViewModel {
    private final SongRepository songRepository;
    private final ArtistRepository artistRepository;

    public String title;
    public String toolbarTitle;
    public Genre genre;
    public ArtistID3 artist;

    private MutableLiveData<List<Child>> songList;

    public ArrayList<String> filters = new ArrayList<>();
    public ArrayList<String> filterNames = new ArrayList<>();

    public int year = 0;
    public int maxNumberByYear = 500;
    public int maxNumberByGenre = 500;

    public SongListPageViewModel(@NonNull Application application) {
        super(application);

        songRepository = new SongRepository();
        artistRepository = new ArtistRepository();
    }

    // Aleatorio: la tanda se conserva al volver a la página; "Otra tanda" la sustituye.
    public static final int RANDOM_BATCH = 50;
    private MutableLiveData<List<Child>> randomSongs;
    private boolean randomLoading = false;

    /** Pide otra tanda de canciones aleatorias. */
    public void refreshRandom() {
        if (randomSongs == null) randomSongs = new MutableLiveData<>();
        if (randomLoading) return;
        randomLoading = true;
        // observeForever y no el ciclo de vida de la vista: si la vista se destruye antes de la
        // respuesta, randomLoading se quedaría a true y no se podría volver a pedir.
        LiveData<List<Child>> request = songRepository.getRandomSampleOrEmpty(RANDOM_BATCH, null);
        request.observeForever(new Observer<List<Child>>() {
            @Override
            public void onChanged(List<Child> songs) {
                request.removeObserver(this);
                randomLoading = false;
                List<Child> previous = randomSongs.getValue();
                if (songs != null && !songs.isEmpty()) {
                    randomSongs.setValue(songs);
                } else {
                    // Fallo o servidor sin canciones: se conserva la tanda anterior, y si no la
                    // había se emite vacía para que la pantalla muestre "Otra tanda".
                    randomSongs.setValue(previous != null ? previous : new ArrayList<>());
                }
            }
        });
    }

    public LiveData<List<Child>> getSongList() {
        if (Constants.MEDIA_RANDOM.equals(title)) {
            if (randomSongs == null) randomSongs = new MutableLiveData<>();
            List<Child> current = randomSongs.getValue();
            // Sin tanda (primera vez o tras un fallo): se pide otra.
            if (current == null || current.isEmpty()) refreshRandom();
            songList = randomSongs;
            return songList;
        }

        songList = new MutableLiveData<>(new ArrayList<>());

        switch (title) {
            case Constants.MEDIA_BY_GENRE:
                songList = songRepository.getRandomSampleWithGenre(maxNumberByGenre, 0, 3000, genre.getGenre());
                break;
            case Constants.MEDIA_BY_ARTIST:
                songList = artistRepository.getTopSongs(artist.getName(), 50);
                break;
            case Constants.MEDIA_BY_GENRES:
                songList = songRepository.getSongsByGenres(filters);
                break;
            case Constants.MEDIA_BY_YEAR:
                songList = songRepository.getRandomSample(maxNumberByYear, year, year + 10);
                break;
            case Constants.MEDIA_STARRED:
                songList = songRepository.getStarredSongs(false, -1);
                break;
        }

        return songList;
    }

    public void getSongsByPage(LifecycleOwner owner) {
        switch (title) {
            case Constants.MEDIA_BY_GENRE:
                int songCount = songList.getValue() != null ? songList.getValue().size() : 0;

                if (songCount > 0 && songCount % maxNumberByGenre != 0) return;

                int page = songCount / maxNumberByGenre;
                songRepository.getSongsByGenre(genre.getGenre(), page).observe(owner, children -> {
                    if (children != null && !children.isEmpty()) {
                        List<Child> currentMedia = songList.getValue();
                        currentMedia.addAll(children);
                        songList.setValue(currentMedia);
                    }
                });
                break;
            case Constants.MEDIA_BY_ARTIST:
            case Constants.MEDIA_BY_GENRES:
            case Constants.MEDIA_BY_YEAR:
            case Constants.MEDIA_STARRED:
                break;
        }
    }

    public String getFiltersTitle() {
        return TextUtils.join(", ", filterNames);
    }
}
