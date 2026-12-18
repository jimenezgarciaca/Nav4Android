package io.github.jimenezgarciaca.nav4android.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import io.github.jimenezgarciaca.nav4android.interfaces.StarCallback;
import io.github.jimenezgarciaca.nav4android.repository.ArtistRepository;
import io.github.jimenezgarciaca.nav4android.repository.FavoriteRepository;
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;
import io.github.jimenezgarciaca.nav4android.util.NetworkUtil;
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry;

import java.util.Date;
import java.util.List;

public class ArtistBottomSheetViewModel extends AndroidViewModel {
    private final ArtistRepository artistRepository;
    private final FavoriteRepository favoriteRepository;
    private LiveData<List<Child>> artistAllTracks;

    private ArtistID3 artist;

    public ArtistBottomSheetViewModel(@NonNull Application application) {
        super(application);

        artistRepository = new ArtistRepository();
        favoriteRepository = new FavoriteRepository();
    }

    public ArtistID3 getArtist() {
        return artist;
    }

    public void setArtist(ArtistID3 artist) {
        this.artist = artist;
        this.artistAllTracks = null; // reset cache on new artist
    }

    /**
     * Lazily fetches and caches all tracks for the current artist.
     * Safe to call multiple times — only one network batch is started per artist.
     */
    public LiveData<List<Child>> getArtistAllTracks() {
        if (artistAllTracks == null) {
            artistAllTracks = artistRepository.getArtistAllTracksLive(artist.getId());
        }
        return artistAllTracks;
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
