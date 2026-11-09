package com.eddyizm.tempus.ui.fragment;

import android.content.ComponentName;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.DrawableRes;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionToken;

import com.eddyizm.tempus.R;
import com.eddyizm.tempus.databinding.FragmentFavoritesBinding;
import com.eddyizm.tempus.databinding.ItemLibrarySectionBinding;
import com.eddyizm.tempus.model.Download;
import com.eddyizm.tempus.repository.SongRepository;
import com.eddyizm.tempus.service.DownloaderManager;
import com.eddyizm.tempus.service.MediaManager;
import com.eddyizm.tempus.service.MediaService;
import com.eddyizm.tempus.subsonic.models.Child;
import com.eddyizm.tempus.ui.activity.MainActivity;
import com.eddyizm.tempus.util.Constants;
import com.eddyizm.tempus.util.DownloadUtil;
import com.eddyizm.tempus.util.ExternalAudioReader;
import com.eddyizm.tempus.util.ExternalAudioWriter;
import com.eddyizm.tempus.util.MappingUtil;
import com.eddyizm.tempus.util.Preferences;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Favoritos: "Reproducir" y "Aleatorio" sobre las canciones favoritas, y acceso a las listas de
 * canciones, álbumes y artistas favoritos.
 */
@UnstableApi
public class FavoritesFragment extends Fragment {
    private FragmentFavoritesBinding bind;
    private MainActivity activity;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;
    private List<Child> starredSongs = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();
        bind = FragmentFavoritesBinding.inflate(inflater, container, false);
        return bind.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        activity.setSupportActionBar(bind.toolbar);
        if (activity.getSupportActionBar() != null) {
            activity.getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            activity.getSupportActionBar().setDisplayShowHomeEnabled(true);
            activity.getSupportActionBar().setTitle(null);
        }
        bind.toolbar.setNavigationOnClickListener(v -> activity.navController.navigateUp());

        Bundle songs = new Bundle();
        songs.putString(Constants.MEDIA_STARRED, Constants.MEDIA_STARRED);
        section(bind.favoritesSongs, R.drawable.ic_favorite, R.string.favorites_songs, R.id.songListPageFragment, songs);

        Bundle albums = new Bundle();
        albums.putString(Constants.ALBUM_STARRED, Constants.ALBUM_STARRED);
        section(bind.favoritesAlbums, R.drawable.ic_albums, R.string.favorites_albums, R.id.albumListPageFragment, albums);

        Bundle artists = new Bundle();
        artists.putString(Constants.ARTIST_STARRED, Constants.ARTIST_STARRED);
        section(bind.favoritesArtists, R.drawable.ic_artists, R.string.favorites_artists, R.id.artistListPageFragment, artists);

        bind.favoritesPlayButton.setOnClickListener(v -> play(false));
        bind.favoritesShuffleButton.setOnClickListener(v -> play(true));

        bind.favoritesDownloadSwitch.setChecked(Preferences.isStarredSyncEnabled());
        bind.favoritesDownloadRow.setOnClickListener(v -> bind.favoritesDownloadSwitch.toggle());
        bind.favoritesDownloadSwitch.setOnCheckedChangeListener((button, checked) -> {
            Preferences.setStarredSyncEnabled(checked);
            if (checked) downloadMissing();
        });

        new SongRepository().getStarredSongs(false, -1).observe(getViewLifecycleOwner(), list -> {
            if (bind == null || list == null) return;
            starredSongs = new ArrayList<>(list);
            boolean any = !starredSongs.isEmpty();
            bind.favoritesPlayButton.setEnabled(any);
            bind.favoritesShuffleButton.setEnabled(any);
            bind.favoritesSubtitle.setText(getString(R.string.generic_list_page_count, starredSongs.size()));
            // Con la descarga activada, se bajan también las favoritas marcadas desde otro sitio.
            if (any && Preferences.isStarredSyncEnabled()) downloadMissing();
        });
    }

    /** Descarga las favoritas que aún no están en el dispositivo. */
    private void downloadMissing() {
        if (starredSongs.isEmpty() || getContext() == null) return;
        int started = 0;
        if (Preferences.getDownloadDirectoryUri() == null) {
            DownloaderManager manager = DownloadUtil.getDownloadTracker(requireContext());
            for (Child song : starredSongs) {
                if (!manager.isDownloaded(song.getId())) {
                    manager.download(MappingUtil.mapDownload(song), new Download(song));
                    started++;
                }
            }
        } else {
            for (Child song : starredSongs) {
                if (ExternalAudioReader.getUri(song) == null) {
                    ExternalAudioWriter.downloadToUserDirectory(requireContext(), song);
                    started++;
                }
            }
        }
        if (started > 0) {
            Toast.makeText(requireContext(),
                    getResources().getQuantityString(R.plurals.songs_download_started, started, started),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void section(ItemLibrarySectionBinding row, @DrawableRes int icon, @StringRes int title,
                         @IdRes int destination, Bundle args) {
        row.sectionIcon.setImageResource(icon);
        row.sectionTitle.setText(title);
        row.getRoot().setOnClickListener(v -> activity.navController.navigate(destination, args));
    }

    private void play(boolean shuffle) {
        if (starredSongs.isEmpty()) return;
        List<Child> songs = new ArrayList<>(starredSongs);
        if (shuffle) Collections.shuffle(songs);
        MediaManager.startQueue(mediaBrowserListenableFuture, songs, 0, getString(R.string.library_title_favorites));
        activity.setBottomSheetInPeek(true);
    }

    @Override
    public void onStart() {
        super.onStart();
        mediaBrowserListenableFuture = new MediaBrowser.Builder(requireContext(),
                new SessionToken(requireContext(), new ComponentName(requireContext(), MediaService.class))).buildAsync();
    }

    @Override
    public void onStop() {
        MediaBrowser.releaseFuture(mediaBrowserListenableFuture);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }
}
