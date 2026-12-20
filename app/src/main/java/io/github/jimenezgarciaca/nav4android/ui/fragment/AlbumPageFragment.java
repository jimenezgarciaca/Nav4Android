package io.github.jimenezgarciaca.nav4android.ui.fragment;

import android.content.ComponentName;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionToken;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.LinearLayoutManager;

import io.github.jimenezgarciaca.nav4android.R;
import io.github.jimenezgarciaca.nav4android.ui.page.AlbumHeaderActions;
import io.github.jimenezgarciaca.nav4android.ui.page.AlbumHeaderHost;
import io.github.jimenezgarciaca.nav4android.databinding.FragmentAlbumPageBinding;
import io.github.jimenezgarciaca.nav4android.glide.CustomGlideRequest;
import io.github.jimenezgarciaca.nav4android.interfaces.ClickCallback;
import io.github.jimenezgarciaca.nav4android.model.Download;
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3;
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;
import io.github.jimenezgarciaca.nav4android.service.MediaManager;
import io.github.jimenezgarciaca.nav4android.service.MediaService;
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity;
import io.github.jimenezgarciaca.nav4android.ui.adapter.SongHorizontalAdapter;
import io.github.jimenezgarciaca.nav4android.ui.dialog.PlaylistChooserDialog;
import io.github.jimenezgarciaca.nav4android.ui.dialog.RatingDialog;
import io.github.jimenezgarciaca.nav4android.util.AssetLinkUtil;
import io.github.jimenezgarciaca.nav4android.util.Constants;
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil;
import io.github.jimenezgarciaca.nav4android.util.MappingUtil;
import io.github.jimenezgarciaca.nav4android.util.MusicUtil;
import io.github.jimenezgarciaca.nav4android.util.UIUtil;
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioWriter;
import io.github.jimenezgarciaca.nav4android.util.Preferences;
import io.github.jimenezgarciaca.nav4android.viewmodel.AlbumPageViewModel;
import io.github.jimenezgarciaca.nav4android.viewmodel.PlaybackViewModel;
import io.github.jimenezgarciaca.nav4android.util.FavoriteRegistry;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@UnstableApi
public class AlbumPageFragment extends Fragment implements ClickCallback {
    private FragmentAlbumPageBinding bind;
    private MainActivity activity;
    private AlbumPageViewModel albumPageViewModel;
    private PlaybackViewModel playbackViewModel;
    private SongHorizontalAdapter songHorizontalAdapter;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;
    private LiveData<ArtistID3> pendingArtist;
    private Observer<ArtistID3> pendingArtistObserver;

    /** @noinspection deprecation*/
    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
    }

    /** @noinspection deprecation*/
    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);
        inflater.inflate(R.menu.album_page_menu, menu);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentAlbumPageBinding.inflate(inflater, container, false);
        View view = bind.getRoot();

        albumPageViewModel = new ViewModelProvider(requireActivity()).get(AlbumPageViewModel.class);
        playbackViewModel = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);

        Bundle args = getArguments();
        if (args == null) {
            Log.e("AlbumPageFragment", "Arguments are null after process restoration.");
            if (activity != null && activity.navController != null) activity.navController.navigateUp();
            return view;
        }

        AlbumID3 albumArg = args.getParcelable(Constants.ALBUM_OBJECT);
        if (albumArg == null) {
            if (activity != null && activity.navController != null) activity.navController.navigateUp();
            return view;
        }

        init(view, albumArg);
        initAppBar();
        initSongsView();

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();

        initializeMediaBrowser();

        MediaManager.registerPlaybackObserver(mediaBrowserListenableFuture, playbackViewModel);
        observePlayback();
    }

    public void onResume() {
        super.onResume();
        if (songHorizontalAdapter != null) setMediaBrowserListenableFuture();
    }

    @Override
    public void onStop() {
        releaseMediaBrowser();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        removePendingArtistObserver();
        super.onDestroyView();
        bind = null;
    }

    private void removePendingArtistObserver() {
        if (pendingArtist != null && pendingArtistObserver != null) {
            pendingArtist.removeObserver(pendingArtistObserver);
        }
        pendingArtist = null;
        pendingArtistObserver = null;
    }

        /** @noinspection deprecation*/
        @Override
        public boolean onOptionsItemSelected(@NonNull MenuItem item) {
            if (item.getItemId() == R.id.action_rate_album) {
                Bundle bundle = new Bundle();
                AlbumID3 album = albumPageViewModel.getAlbum().getValue();
                bundle.putParcelable(Constants.ALBUM_OBJECT, album.strippedForNav());
                RatingDialog dialog = new RatingDialog();
                dialog.setArguments(bundle);
                dialog.show(requireActivity().getSupportFragmentManager(), null);
                return true;
            }

        if (item.getItemId() == R.id.action_download_album) {
            downloadAlbum();
            return true;
        }
        if (item.getItemId() == R.id.action_add_to_playlist) {
            List<Child> songs = albumPageViewModel.getAlbumSongLiveList().getValue();
            if (songs == null || songs.isEmpty()) {
                return true;
            }
            Bundle bundle = new Bundle();
            bundle.putParcelableArrayList(Constants.TRACKS_OBJECT, new ArrayList<>(songs));

            PlaylistChooserDialog dialog = new PlaylistChooserDialog();
            dialog.setArguments(bundle);
            dialog.show(requireActivity().getSupportFragmentManager(), null);
            return true;
        }
        if (item.getItemId() == R.id.action_play_next || item.getItemId() == R.id.action_add_to_queue) {
            boolean playNext = item.getItemId() == R.id.action_play_next;
            List<Child> songs = albumPageViewModel.getAlbumSongLiveList().getValue();
            if (songs == null || songs.isEmpty()) {
                return true;
            }
            MediaManager.enqueue(mediaBrowserListenableFuture, songs, playNext);
            activity.setBottomSheetInPeek(true);
            return true;
        }

        return false;
    }

    private void init(View view, AlbumID3 albumArg) {
        albumPageViewModel.setAlbum(getViewLifecycleOwner(), albumArg);
        AlbumHeaderHost.attach(bind.albumHeaderComposeView, albumPageViewModel.getAlbum(),
                albumPageViewModel.getAlbumInfo(), albumPageViewModel.getAlbumSongLiveList(), headerActions());
    }

    /** Acciones de la cabecera en Compose (R3, esquema A). */
    private AlbumHeaderActions headerActions() {
        return new AlbumHeaderActions() {
            @Override
            public void onPlay() {
                List<Child> songs = albumPageViewModel.getAlbumSongLiveList().getValue();
                if (songs == null || songs.isEmpty()) return;
                AlbumID3 album = albumPageViewModel.getAlbum().getValue();
                MediaManager.startQueue(mediaBrowserListenableFuture, songs, 0, album != null ? album.getName() : null);
                activity.setBottomSheetInPeek(true);
            }

            @Override
            public void onShuffle() {
                List<Child> songs = albumPageViewModel.getAlbumSongLiveList().getValue();
                if (songs == null || songs.isEmpty()) return;
                // Se baraja una copia: la lista del viewmodel es la que suena con "Reproducir".
                List<Child> shuffled = new ArrayList<>(songs);
                Collections.shuffle(shuffled);
                AlbumID3 album = albumPageViewModel.getAlbum().getValue();
                MediaManager.startQueue(mediaBrowserListenableFuture, shuffled, 0, album != null ? album.getName() : null);
                activity.setBottomSheetInPeek(true);
            }

            @Override
            public void onFavorite() {
                albumPageViewModel.setFavorite();
            }

            @Override
            public void onDownload() {
                downloadAlbum();
            }

            @Override
            public void onArtist() {
                openArtist();
            }

            @Override
            public void onYear(int year) {
                openYearLink(year);
            }
        };
    }

    private void initAppBar() {
        activity.setSupportActionBar(bind.animToolbar);

        if (activity.getSupportActionBar() != null) {
            activity.getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            activity.getSupportActionBar().setDisplayShowHomeEnabled(true);
        }

        albumPageViewModel.getAlbum().observe(getViewLifecycleOwner(), album -> {
            if (bind != null && album != null) bind.animToolbar.setTitle(album.getName());
        });

        bind.animToolbar.setNavigationOnClickListener(v -> activity.navController.navigateUp());

        Objects.requireNonNull(bind.animToolbar.getOverflowIcon()).setTint(requireContext().getResources().getColor(R.color.titleTextColor, null));
    }

    private void openArtist() {
        removePendingArtistObserver();
        pendingArtist = albumPageViewModel.getArtist();
        pendingArtistObserver = artist -> {
            removePendingArtistObserver();
            if (artist == null) {
                Toast.makeText(requireContext(), R.string.album_error_retrieving_artist, Toast.LENGTH_SHORT).show();
                return;
            }

            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ARTIST_OBJECT, artist.strippedForNav());
            activity.navController.navigate(R.id.artistPageFragment, bundle);
        };
        pendingArtist.observe(getViewLifecycleOwner(), pendingArtistObserver);
    }

    private void initSongsView() {
        bind.songRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        // Sin tamaño fijo: el adaptador carga en diferido y la lista se quedaría medida vacía.

        /* Edge-to-edge dynamic inset for bottom padding */
        bind.songRecyclerView.setClipToPadding(false);
        bind.songRecyclerView.post(() -> {
            if (bind == null) return;
            int peekHeight = (int) getResources().getDimension(R.dimen.bottom_sheet_behavior_peek_height);
            WindowInsetsCompat rootInsets = ViewCompat.getRootWindowInsets(
                    requireActivity().getWindow().getDecorView());
            int navBottom = rootInsets == null ? 0
                    : rootInsets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom;
            bind.songRecyclerView.setPadding(
                    bind.songRecyclerView.getPaddingLeft(),
                    bind.songRecyclerView.getPaddingTop(),
                    bind.songRecyclerView.getPaddingRight(),
                    navBottom+peekHeight);
        });

        // Synchronize scrolling if info scroll view exists (landscape)
        if (bind.getRoot().findViewById(R.id.album_info_scroll_view) != null) {
            androidx.core.widget.NestedScrollView albumInfoScrollView = bind.getRoot().findViewById(R.id.album_info_scroll_view);
            bind.songRecyclerView.addOnScrollListener(new androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
                @Override
                public void onScrolled(@NonNull androidx.recyclerview.widget.RecyclerView recyclerView, int dx, int dy) {
                    super.onScrolled(recyclerView, dx, dy);
                    albumInfoScrollView.scrollBy(0, dy);
                }
            });
        }

        // Un solo adaptador y un solo observador de canciones. El álbum se vuelve a publicar al
        // llegar el completo (con los títulos de disco) y con cada favorito: solo se le pasa al
        // adaptador, sin recrearlo, para no perder el desplazamiento.
        songHorizontalAdapter = new SongHorizontalAdapter(getViewLifecycleOwner(), this, false, false, albumPageViewModel.getAlbum().getValue());
        bind.songRecyclerView.setAdapter(songHorizontalAdapter);
        setMediaBrowserListenableFuture();
        reapplyPlayback();

        albumPageViewModel.getAlbum().observe(getViewLifecycleOwner(), album -> {
            if (album != null) songHorizontalAdapter.setAlbum(album);
        });
        albumPageViewModel.getAlbumSongLiveList().observe(getViewLifecycleOwner(), songs -> {
            songHorizontalAdapter.setItems(songs);
            reapplyPlayback();
        });
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = new MediaBrowser.Builder(requireContext(), new SessionToken(requireContext(), new ComponentName(requireContext(), MediaService.class))).buildAsync();
    }

    private void releaseMediaBrowser() {
        MediaBrowser.releaseFuture(mediaBrowserListenableFuture);
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        MediaManager.startQueue(mediaBrowserListenableFuture, bundle.getParcelableArrayList(Constants.TRACKS_OBJECT), bundle.getInt(Constants.ITEM_POSITION));
        activity.setBottomSheetInPeek(true);
    }

    @Override
    public void onMediaLongClick(Bundle bundle) {
        Navigation.findNavController(requireView()).navigate(R.id.songBottomSheetDialog, bundle);
    }

    private void observePlayback() {
        playbackViewModel.getCurrentSongId().observe(getViewLifecycleOwner(), id -> {
            if (songHorizontalAdapter != null) {
                Boolean playing = playbackViewModel.getIsPlaying().getValue();
                songHorizontalAdapter.setPlaybackState(id, playing != null && playing);
            }
        });
        playbackViewModel.getIsPlaying().observe(getViewLifecycleOwner(), playing -> {
            if (songHorizontalAdapter != null) {
                String id = playbackViewModel.getCurrentSongId().getValue();
                songHorizontalAdapter.setPlaybackState(id, playing != null && playing);
            }
        });
    }

    private void reapplyPlayback() {
        if (songHorizontalAdapter != null) {
            String id = playbackViewModel.getCurrentSongId().getValue();
            Boolean playing = playbackViewModel.getIsPlaying().getValue();
            songHorizontalAdapter.setPlaybackState(id, playing != null && playing);
        }
    }

    private void setMediaBrowserListenableFuture() {
        songHorizontalAdapter.setMediaBrowserListenableFuture(mediaBrowserListenableFuture);
    }

    private void openYearLink(int year) {
        AssetLinkUtil.AssetLink link = buildYearLink(year);
        if (link != null) {
            activity.openAssetLink(link);
        }
    }

    private AssetLinkUtil.AssetLink buildYearLink(int year) {
        if (year <= 0) return null;
        return AssetLinkUtil.buildAssetLink(AssetLinkUtil.TYPE_YEAR, String.valueOf(year));
    }

    private void downloadAlbum() {
        List<Child> songs = albumPageViewModel.getAlbumSongLiveList().getValue();
        if (songs == null || songs.isEmpty()) return;
        if (Preferences.getDownloadDirectoryUri() == null) {
            DownloadUtil.getDownloadTracker(requireContext()).download(
                MappingUtil.mapDownloads(songs),
                songs.stream().map(Download::new).collect(Collectors.toList())
            );
        } else {
            songs.forEach(child -> ExternalAudioWriter.downloadToUserDirectory(requireContext(), child));
        }
        Toast.makeText(requireContext(), R.string.album_page_download_started, Toast.LENGTH_SHORT).show();
    }
}
