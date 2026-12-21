package io.github.jimenezgarciaca.nav4android.viewmodel;

import static java.util.stream.Collectors.groupingBy;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import io.github.jimenezgarciaca.nav4android.interfaces.StarCallback;
import io.github.jimenezgarciaca.nav4android.repository.AlbumRepository;
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository;
import io.github.jimenezgarciaca.nav4android.repository.FavoriteRepository;
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3;
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3;
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistInfo2;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;
import io.github.jimenezgarciaca.nav4android.util.NetworkUtil;
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry;

import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Iterator;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public class ArtistPageViewModel extends AndroidViewModel {
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final FavoriteRepository favoriteRepository;

    private ArtistID3 artist;

    private final MutableLiveData<List<AlbumID3>> appearsOn = new MutableLiveData<>();
    private final MutableLiveData<Map<String, List<AlbumID3>>> mapOfAlbums = new MutableLiveData<>();

    public ArtistPageViewModel(@NonNull Application application) {
        super(application);

        albumRepository = new AlbumRepository();
        artistRepository = new ArtistRepository();
        favoriteRepository = new FavoriteRepository();
    }

    public void fetchCategorizedAlbums(androidx.lifecycle.LifecycleOwner owner) {
        artistRepository.getArtist(artist.getId()).observe(owner, artistWithAlbums -> {
            if (artistWithAlbums != null && artistWithAlbums instanceof io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistWithAlbumsID3) {
                java.util.function.Predicate<AlbumID3> sameArtist = a -> Objects.equals(a.getArtistId(), Objects.requireNonNull(artist.getId()));
                io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistWithAlbumsID3 fullArtist = (io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistWithAlbumsID3) artistWithAlbums;
                List<AlbumID3> allAlbums = fullArtist.getAlbums();
                if (allAlbums != null) {
                    allAlbums.sort(Comparator.comparing(AlbumID3::getYear).reversed());

                    List<AlbumID3> primaryAlbums = allAlbums.stream()
                            .filter(sameArtist)
                            .collect(Collectors.toList());
                    mapOfAlbums.setValue(
                            primaryAlbums.stream()
                                    .collect(groupingBy(ArtistPageViewModel::sectionType)));

                } else {
                    mapOfAlbums.setValue(Collections.emptyMap());
                    appearsOn.setValue(Collections.emptyList());
                }
                if (allAlbums != null) {
                    allAlbums.sort(Comparator.comparing(AlbumID3::getYear).reversed());

                    appearsOn.setValue(allAlbums.stream()
                            .filter(a -> !sameArtist.test(a))
                            .collect(Collectors.toList())
                    );
                }
            }
        });
    }

    /**
     * The section an album is filed under, never blank: AlbumSectionsAdapter titles a
     * section outside its own list from the first character of this value.
     */
    static String sectionType(AlbumID3 album) {
        List<String> releaseTypes = album.getReleaseTypes();

        if (releaseTypes != null && !releaseTypes.isEmpty() && releaseTypes.get(0) != null) {
            String releaseType = releaseTypes.get(0).trim().toLowerCase(java.util.Locale.ROOT);
            if (!releaseType.isEmpty()) {
                return releaseType;
            }
        }

        return getAutoType(album);
    }

    private static String getAutoType(AlbumID3 album) {
        // Fallback to song count if releaseTypes is not available
        int songCount = album.getSongCount() != null ? album.getSongCount() : 0;
        if (songCount >= 8) {
            return "album";
        } else if (songCount <= 2) {
            return "single";
        } else {
            return "ep";
        }
    }

    public LiveData<Map<String, List<AlbumID3>>> getMapOfAlbums() { return mapOfAlbums; }
    public LiveData<List<AlbumID3>> getAppearsOn() { return appearsOn; }

    public LiveData<ArtistInfo2> getArtistInfo(String id) {
        return artistRepository.getArtistFullInfo(id);
    }

    private LiveData<List<Child>> topSongs;
    private String topSongsFor;

    /** Una sola consulta por artista: la pantalla lo lee en cada redibujado. */
    public LiveData<List<Child>> getArtistTopSongList() {
        String name = artist.getName();
        if (topSongs == null || !java.util.Objects.equals(topSongsFor, name)) {
            topSongs = artistRepository.getTopSongs(name, 20);
            topSongsFor = name;
        }
        return topSongs;
    }

    public LiveData<List<Child>> getArtistShuffleList() {
        return artistRepository.getRandomSong(artist, 50);
    }

    public ArtistID3 getArtist() {
        return artist;
    }

    public void setArtist(ArtistID3 artist) {
        this.artist = artist;
        // El viewmodel es de la actividad: se vacían los álbumes del artista anterior para no
        // mostrarlos mientras carga este, ni quedarse con ellos si la carga falla.
        mapOfAlbums.setValue(null);
        appearsOn.setValue(null);
    }

    public void setFavorite() {
        if (FavoriteRegistry.resolve(FavoriteRegistry.Kind.ARTIST, artist.getId(), artist.getStarred() != null)) {
            if (NetworkUtil.isOffline()) {
                removeFavoriteOffline();
            } else {
                removeFavoriteOnline();
            }
        } else {
            if (NetworkUtil.isOffline()) {
                setFavoriteOffline();
            } else {
                setFavoriteOnline();
            }
        }
    }

    private void removeFavoriteOffline() {
        favoriteRepository.starLater(null, null, artist.getId(), false);
        artist.setStarred(null);
    }

    private void removeFavoriteOnline() {
        favoriteRepository.unstar(null, null, artist.getId(), new StarCallback() {
            @Override
            public void onError() {
                favoriteRepository.starLater(null, null, artist.getId(), false);
            }
        });

        artist.setStarred(null);
    }

        private void setFavoriteOffline() {
        favoriteRepository.starLater(null, null, artist.getId(), true);
        artist.setStarred(new Date());
    }

    private void setFavoriteOnline() {
        favoriteRepository.star(null, null, artist.getId(), new StarCallback() {
            @Override
            public void onError() {
                favoriteRepository.starLater(null, null, artist.getId(), true);
            }
        });

        artist.setStarred(new Date());
    }

}
