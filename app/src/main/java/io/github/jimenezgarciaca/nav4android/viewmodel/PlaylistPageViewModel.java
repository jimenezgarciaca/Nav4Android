package io.github.jimenezgarciaca.nav4android.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.media3.common.util.UnstableApi;

import io.github.jimenezgarciaca.nav4android.model.PinnedPlaylist;
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist;

import java.util.ArrayList;
import java.util.List;

@UnstableApi
public class PlaylistPageViewModel extends AndroidViewModel {
    private final PlaylistRepository playlistRepository;
    private final androidx.lifecycle.Observer<Boolean> playlistUpdateObserver;

    private Playlist playlist;
    private boolean isOffline;
    private String reportedGonePlaylistId;
    private int fetchSequence;

    private final MutableLiveData<List<Child>> songLiveList = new MutableLiveData<>();
    private final MutableLiveData<Boolean> playlistMissingEvent = new MutableLiveData<>();

    public PlaylistPageViewModel(@NonNull Application application) {
        super(application);

        playlistRepository = new PlaylistRepository();
        playlistUpdateObserver = needsRefresh -> {
            if (needsRefresh != null && needsRefresh && playlist != null) {
                refreshSongs();
            }
        };
        playlistRepository.getPlaylistUpdateTrigger().observeForever(playlistUpdateObserver);
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        playlistRepository.getPlaylistUpdateTrigger().removeObserver(playlistUpdateObserver);
    }

    public LiveData<Boolean> getPlaylistMissingEvent() {
        return playlistMissingEvent;
    }

    public void clearPlaylistMissingEvent() {
        playlistMissingEvent.setValue(false);
    }

    public LiveData<List<Child>> getPlaylistSongLiveList() {
        if (songLiveList.getValue() == null && playlist != null) {
            refreshSongs();
        }
        return songLiveList;
    }

    /** The list as it stands, without starting a fetch. */
    public LiveData<List<Child>> songs() {
        return songLiveList;
    }

    public void refreshSongs() {
        if (playlist == null) return;
        int sequence = ++fetchSequence;
        String forPlaylist = playlist.getId();
        LiveData<List<Child>> remoteData = playlistRepository.getPlaylistSongs(forPlaylist, true, () -> playlistMissing(forPlaylist));
        remoteData.observeForever(new androidx.lifecycle.Observer<List<Child>>() {
            @Override
            public void onChanged(List<Child> songs) {
                remoteData.removeObserver(this);
                // An answer for a playlist the page has left is dropped. When a newer fetch has
                // been issued since, the answer is dropped too, unless the page has no list at
                // all, where a list beats none until the newest fetch lands.
                if (playlist == null || !forPlaylist.equals(playlist.getId())) return;
                boolean movedPast = sequence != fetchSequence;
                if (songs == null) {
                    if (!movedPast && songLiveList.getValue() == null) playlistMissing(forPlaylist);
                    return;
                }
                if (movedPast && songLiveList.getValue() != null) return;
                songLiveList.setValue(songs);
            }
        });
    }

    /**
     * The server said playlistId is gone, or a page with nothing to show got an empty answer.
     * Raised only while this view model still holds the playlist, since the read that learned it
     * may have been sent before the user opened another playlist, and only once per setPlaylist
     * call, since a page opened for a gone playlist learns it from each fetch it issued, some
     * after the dialog's OK has cleared the event.
     */
    private void playlistMissing(String playlistId) {
        if (playlist != null && playlist.getId().equals(playlistId) && !playlistId.equals(reportedGonePlaylistId)) {
            reportedGonePlaylistId = playlistId;
            playlistMissingEvent.setValue(true);
        }
    }

    public Playlist getPlaylist() {
        return playlist;
    }

    public void setPlaylist(Playlist playlist) {
        boolean isDifferentPlaylist = this.playlist == null || !this.playlist.getId().equals(playlist.getId());

        this.playlist = playlist;
        reportedGonePlaylistId = null;

        if (isDifferentPlaylist) {
            this.songLiveList.setValue(null); // Clear old data immediately
            playlistMissingEvent.setValue(false);
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    public LiveData<Boolean> isPinned(LifecycleOwner owner) {
        MutableLiveData<Boolean> isPinnedLive = new MutableLiveData<>();

        playlistRepository.getPinnedPlaylists().observe(owner, playlists -> {
            isPinnedLive.postValue(playlists.stream().anyMatch(obj -> obj.getPlaylistId().equals(playlist.getId())));
        });

        return isPinnedLive;
    }

    @OptIn(markerClass = UnstableApi.class)
    public void setPinned(boolean isNowPinned) {
        playlistRepository.insertIfAbsent(playlist);

        if (isNowPinned) {
            playlistRepository.pin(playlist.getId());
        } else {
            playlistRepository.unpin(playlist.getId());
        }
    }

    public LiveData<Boolean> isKeptSynced() {
        if (playlist == null) return new MutableLiveData<>(false);
        return playlistRepository.isKeptSynced(playlist.getId());
    }

    public boolean setKeptSynced(boolean kept) {
        if (playlist == null) return false;
        playlistRepository.insertIfAbsent(playlist);
        return playlistRepository.setKeptSynced(playlist.getId(), kept);
    }

    public void updateLastPlayed(String playlistId) {
        playlistRepository.updateLastPlayed(playlistId);
    }
}
