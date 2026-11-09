package com.eddyizm.tempus.viewmodel;

import android.app.Application;
import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.media3.common.util.UnstableApi;

import com.eddyizm.tempus.interfaces.StarCallback;
import com.eddyizm.tempus.model.Download;
import com.eddyizm.tempus.model.Queue;
import com.eddyizm.tempus.repository.AlbumRepository;
import com.eddyizm.tempus.repository.ArtistRepository;
import com.eddyizm.tempus.repository.FavoriteRepository;
import com.eddyizm.tempus.repository.QueueRepository;
import com.eddyizm.tempus.repository.SongRepository;
import com.eddyizm.tempus.subsonic.models.AlbumID3;
import com.eddyizm.tempus.subsonic.models.ArtistID3;
import com.eddyizm.tempus.subsonic.models.Child;
import com.eddyizm.tempus.util.Constants;
import com.eddyizm.tempus.util.DownloadUtil;
import com.eddyizm.tempus.util.MappingUtil;
import com.eddyizm.tempus.util.NetworkUtil;
import com.eddyizm.tempus.util.Preferences;
import com.eddyizm.tempus.util.FavoriteRegistry;

import java.util.Date;
import java.util.List;
import java.util.Objects;

@OptIn(markerClass = UnstableApi.class)
public class PlayerBottomSheetViewModel extends AndroidViewModel {
    private static final String TAG = "PlayerBottomSheetViewModel";

    private final SongRepository songRepository;
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final QueueRepository queueRepository;
    private final FavoriteRepository favoriteRepository;
    private final MutableLiveData<Child> liveMedia = new MutableLiveData<>(null);
    private final MutableLiveData<AlbumID3> liveAlbum = new MutableLiveData<>(null);
    private final MutableLiveData<ArtistID3> liveArtist = new MutableLiveData<>(null);
    private String currentSongId;
    private String currentAlbumId;
    private String currentArtistId;

    public PlayerBottomSheetViewModel(@NonNull Application application) {
        super(application);

        songRepository = new SongRepository();
        albumRepository = new AlbumRepository();
        artistRepository = new ArtistRepository();
        queueRepository = new QueueRepository();
        favoriteRepository = new FavoriteRepository();
    }

    public LiveData<List<Queue>> getQueueSong() {
        return queueRepository.getLiveQueue();
    }

    public void setFavorite(Context context, Child media) {
        if (media != null) {
            if (FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, media.getId(), media.getStarred() != null)) {
                if (NetworkUtil.isOffline()) {
                    removeFavoriteOffline(media);
                } else {
                    removeFavoriteOnline(media);
                }
            } else {
                if (NetworkUtil.isOffline()) {
                    setFavoriteOffline(media);
                } else {
                    setFavoriteOnline(context, media);
                }
            }
        }
    }

    private void removeFavoriteOffline(Child media) {
        favoriteRepository.starLater(media.getId(), null, null, false);
        media.setStarred(null);
    }

    private void removeFavoriteOnline(Child media) {
        favoriteRepository.unstar(media.getId(), null, null, new StarCallback() {
            @Override
            public void onError() {
                favoriteRepository.starLater(media.getId(), null, null, false);
            }
        });
        media.setStarred(null);
    }

    private void setFavoriteOffline(Child media) {
        favoriteRepository.starLater(media.getId(), null, null, true);
        media.setStarred(new Date());
    }

    private void setFavoriteOnline(Context context, Child media) {
        favoriteRepository.star(media.getId(), null, null, new StarCallback() {
            @Override
            public void onError() {
                favoriteRepository.starLater(media.getId(), null, null, true);
            }
        });

        media.setStarred(new Date());

        if (Preferences.isStarredSyncEnabled() && Preferences.getDownloadDirectoryUri() == null) {
            DownloadUtil.getDownloadTracker(context).download(
                    MappingUtil.mapDownload(media),
                    new Download(media)
            );
        }
    }

    public LiveData<Child> getLiveMedia() {
        return liveMedia;
    }

    public void setLiveMedia(LifecycleOwner owner, String mediaType, String mediaId) {
        currentSongId = mediaId;

        if (Constants.MEDIA_TYPE_MUSIC.equals(mediaType) && !TextUtils.isEmpty(mediaId)) {
            songRepository.getSong(mediaId).observe(owner, song -> {
                if (Objects.equals(currentSongId, mediaId)) liveMedia.postValue(song);
            });
        } else {
            liveMedia.postValue(null);
        }
    }

    public LiveData<AlbumID3> getLiveAlbum() {
        return liveAlbum;
    }

    /**
     * Llega en cada salto y cambio de metadatos: solo se pide el álbum si no es el que ya hay,
     * y una respuesta que llega cuando ya suena otra pista se descarta. Si no, tocar el título
     * podía abrir el álbum de la pista anterior.
     */
    public void setLiveAlbum(LifecycleOwner owner, String mediaType, String albumId) {
        String id = Constants.MEDIA_TYPE_MUSIC.equals(mediaType) && !TextUtils.isEmpty(albumId) ? albumId : null;
        currentAlbumId = id;

        AlbumID3 current = liveAlbum.getValue();
        if (id != null && current != null && id.equals(current.getId())) return;
        if (current != null) liveAlbum.postValue(null);
        if (id == null) return;

        albumRepository.getAlbum(id).observe(owner, album -> {
            if (Objects.equals(currentAlbumId, id)) liveAlbum.setValue(album);
        });
    }

    public LiveData<ArtistID3> getLiveArtist() {
        return liveArtist;
    }

    /** Igual que setLiveAlbum, para el artista. */
    public void setLiveArtist(LifecycleOwner owner, String mediaType, String artistId) {
        String id = Constants.MEDIA_TYPE_MUSIC.equals(mediaType) && !TextUtils.isEmpty(artistId) ? artistId : null;
        currentArtistId = id;

        ArtistID3 current = liveArtist.getValue();
        if (id != null && current != null && id.equals(current.getId())) return;
        if (current != null) liveArtist.postValue(null);
        if (id == null) return;

        artistRepository.getArtist(id).observe(owner, artist -> {
            if (Objects.equals(currentArtistId, id)) liveArtist.setValue(artist);
        });
    }
}
