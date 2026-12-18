package io.github.jimenezgarciaca.nav4android.ui.fragment;

import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionToken;

import io.github.jimenezgarciaca.nav4android.R;
import io.github.jimenezgarciaca.nav4android.databinding.FragmentFavoritesBinding;
import io.github.jimenezgarciaca.nav4android.databinding.ItemLibrarySectionBinding;
import io.github.jimenezgarciaca.nav4android.model.Download;
import io.github.jimenezgarciaca.nav4android.repository.SongRepository;
import io.github.jimenezgarciaca.nav4android.service.DownloaderManager;
import io.github.jimenezgarciaca.nav4android.service.MediaManager;
import io.github.jimenezgarciaca.nav4android.service.MediaService;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity;
import io.github.jimenezgarciaca.nav4android.util.Constants;
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil;
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioReader;
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioWriter;
import io.github.jimenezgarciaca.nav4android.util.MappingUtil;
import io.github.jimenezgarciaca.nav4android.util.Preferences;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
            if (checked) downloadMissing(starredSongs);
        });

        // Sin valor inicial vacío: el subtítulo queda en blanco hasta que responde el servidor, en
        // vez de decir "0 canciones" mientras tanto.
        new SongRepository().getStarredSongsOrEmpty().observe(getViewLifecycleOwner(), list -> {
            if (bind == null || list == null) return;
            starredSongs = new ArrayList<>(list);
            boolean any = !starredSongs.isEmpty();
            bind.favoritesPlayButton.setEnabled(any);
            bind.favoritesShuffleButton.setEnabled(any);
            bind.favoritesSubtitle.setText(getString(R.string.generic_list_page_count, starredSongs.size()));
            // Con la descarga activada se bajan también las marcadas desde otro sitio, una vez por
            // sesión (al activarla se hace siempre).
            if (any && Preferences.isStarredSyncEnabled() && !sweptThisSession) {
                sweptThisSession = true;
                downloadMissing(starredSongs);
            }
        });
    }

    private static boolean sweptThisSession = false;
    private static final ExecutorService SWEEP = Executors.newSingleThreadExecutor();

    /**
     * Descarga las favoritas que aún no están en el dispositivo. La comprobación va fuera del hilo
     * principal: consulta la base de datos o la carpeta propia canción a canción.
     */
    private void downloadMissing(List<Child> songs) {
        if (songs.isEmpty() || getContext() == null) return;
        Context app = requireContext().getApplicationContext();
        List<Child> snapshot = new ArrayList<>(songs);
        Handler main = new Handler(Looper.getMainLooper());

        SWEEP.execute(() -> {
            if (Preferences.getDownloadDirectoryUri() == null) {
                DownloaderManager manager = DownloadUtil.getDownloadTracker(app);
                List<Child> missing = new ArrayList<>();
                List<MediaItem> requests = new ArrayList<>();
                for (Child song : snapshot) {
                    if (manager.isDownloaded(song.getId())) continue;
                    missing.add(song);
                    requests.add(MappingUtil.mapDownload(song));
                }
                main.post(() -> {
                    for (int i = 0; i < missing.size(); i++) {
                        manager.download(requests.get(i), new Download(missing.get(i)));
                    }
                    notifyStarted(app, missing.size());
                });
            } else {
                List<Child> missing = new ArrayList<>();
                for (Child song : snapshot) {
                    if (ExternalAudioWriter.isPending(song.getId())) continue;
                    if (ExternalAudioReader.getUri(song) == null) missing.add(song);
                }
                main.post(() -> {
                    for (Child song : missing) ExternalAudioWriter.downloadToUserDirectory(app, song);
                    notifyStarted(app, missing.size());
                });
            }
        });
    }

    private static void notifyStarted(Context context, int count) {
        if (count <= 0) return;
        Toast.makeText(context,
                context.getResources().getQuantityString(R.plurals.songs_download_started, count, count),
                Toast.LENGTH_SHORT).show();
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
