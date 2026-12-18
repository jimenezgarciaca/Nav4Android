package io.github.jimenezgarciaca.nav4android.ui.fragment;

import android.content.ComponentName;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionToken;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import io.github.jimenezgarciaca.nav4android.R;
import io.github.jimenezgarciaca.nav4android.databinding.FragmentHomeTabMusicBinding;
import io.github.jimenezgarciaca.nav4android.databinding.ViewHomeSectionHeaderBinding;
import io.github.jimenezgarciaca.nav4android.repository.SimilarRadio;
import io.github.jimenezgarciaca.nav4android.repository.SongRepository;
import io.github.jimenezgarciaca.nav4android.service.MediaManager;
import io.github.jimenezgarciaca.nav4android.service.MediaService;
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity;
import io.github.jimenezgarciaca.nav4android.ui.home.HomeCardAdapter;
import io.github.jimenezgarciaca.nav4android.ui.home.HomeItem;
import io.github.jimenezgarciaca.nav4android.ui.home.HomeQuickAccessAdapter;
import io.github.jimenezgarciaca.nav4android.util.Constants;
import io.github.jimenezgarciaca.nav4android.util.MusicUtil;
import io.github.jimenezgarciaca.nav4android.viewmodel.HomeViewModel;
import io.github.jimenezgarciaca.nav4android.viewmodel.MainViewModel;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Inicio al estilo Spotify (fase 5):
 * accesos rápidos (Favoritos y lo escuchado hace poco), tus mezclas (favoritos, descubrimiento y
 * radios de tus artistas más escuchados), añadidos recientemente, más escuchados y álbumes al azar.
 *
 * Las filas no usan setHasFixedSize: con altura wrap_content y datos que llegan después, una lista
 * de tamaño fijo se queda medida a cero y no se ve hasta que algo vuelve a pedir el diseño (lo que
 * pasaba con "Pistas destacadas").
 */
@UnstableApi
public class HomeTabMusicFragment extends Fragment implements HomeItem.Listener {
    private static final int MAX_ARTIST_MIXES = 4;
    private static final int DISCOVERY_SIZE = 50;

    private FragmentHomeTabMusicBinding bind;
    private MainActivity activity;
    private HomeViewModel homeViewModel;
    private MainViewModel mainViewModel;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    private HomeQuickAccessAdapter quickAccessAdapter;
    private HomeCardAdapter mixesAdapter;
    private HomeCardAdapter newestAdapter;
    private HomeCardAdapter frequentAdapter;
    private HomeCardAdapter randomAdapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();
        bind = FragmentHomeTabMusicBinding.inflate(inflater, container, false);
        homeViewModel = new ViewModelProvider(requireActivity()).get(HomeViewModel.class);
        mainViewModel = new ViewModelProvider(requireActivity()).get(MainViewModel.class);
        return bind.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        quickAccessAdapter = new HomeQuickAccessAdapter(this);
        bind.quickAccessRecyclerView.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        bind.quickAccessRecyclerView.setAdapter(quickAccessAdapter);
        updateQuickAccess(null);

        mixesAdapter = initRow(bind.mixesRecyclerView);
        header(bind.mixesHeader, R.string.home_section_mixes, null);
        updateMixes();

        newestAdapter = initRow(bind.newestRecyclerView);
        header(bind.newestHeader, R.string.home_title_recently_added, Constants.ALBUM_RECENTLY_ADDED);

        frequentAdapter = initRow(bind.frequentRecyclerView);
        header(bind.frequentHeader, R.string.home_title_most_played, Constants.ALBUM_MOST_PLAYED);

        randomAdapter = initRow(bind.randomRecyclerView);
        header(bind.randomHeader, R.string.home_section_random, null);

        homeViewModel.getRecentAlbums().observe(getViewLifecycleOwner(), albums -> {
            stopRefreshing();
            reserveQuickAccessHeight(albums == null);
            updateQuickAccess(albums);
            updateMixes();
        });
        homeViewModel.getFrequentAlbums().observe(getViewLifecycleOwner(), albums -> {
            stopRefreshing();
            showAlbums(bind.frequentSection, frequentAdapter, albums);
            updateMixes();
        });
        homeViewModel.getNewestAlbums().observe(getViewLifecycleOwner(), albums -> {
            stopRefreshing();
            showAlbums(bind.newestSection, newestAdapter, albums);
        });
        homeViewModel.getRandomAlbums().observe(getViewLifecycleOwner(), albums -> {
            stopRefreshing();
            showAlbums(bind.randomSection, randomAdapter, albums);
        });

        bind.homeSwipeRefresh.setOnRefreshListener(() -> homeViewModel.refresh());

        // Al cambiar de biblioteca en la barra superior se vuelve a cargar.
        mainViewModel.getActiveMusicFolderId().observe(getViewLifecycleOwner(), id -> homeViewModel.loadIfNeeded());
        homeViewModel.loadIfNeeded();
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

    private HomeCardAdapter initRow(RecyclerView recyclerView) {
        HomeCardAdapter adapter = new HomeCardAdapter(this);
        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        recyclerView.setAdapter(adapter);
        return adapter;
    }

    private void header(ViewHomeSectionHeaderBinding header, int title, @Nullable String seeAllKey) {
        header.sectionTitle.setText(title);
        if (seeAllKey == null) {
            header.sectionSeeAll.setVisibility(View.GONE);
            return;
        }
        header.sectionSeeAll.setVisibility(View.VISIBLE);
        header.sectionSeeAll.setOnClickListener(v -> {
            Bundle bundle = new Bundle();
            bundle.putString(seeAllKey, seeAllKey);
            activity.navController.navigate(R.id.albumListPageFragment, bundle);
        });
    }

    /**
     * Mientras llegan los recientes, la cuadrícula ocupa ya sus cuatro filas: si no, aparece con
     * una (Favoritos) y al llegar los álbumes empuja hacia abajo todo lo demás.
     */
    private void reserveQuickAccessHeight(boolean reserve) {
        if (bind == null) return;
        int rows = (HomeViewModel.QUICK_ACCESS_ALBUMS + 1 + 1) / 2;
        int rowHeight = getResources().getDimensionPixelSize(R.dimen.home_quick_access_row_height);
        bind.quickAccessRecyclerView.setMinimumHeight(reserve ? rows * rowHeight : 0);
    }

    private void stopRefreshing() {
        if (bind != null) bind.homeSwipeRefresh.setRefreshing(false);
    }

    private void showAlbums(View section, HomeCardAdapter adapter, @Nullable List<AlbumID3> albums) {
        if (albums == null || albums.isEmpty()) {
            section.setVisibility(View.GONE);
            return;
        }
        List<HomeItem> items = new ArrayList<>();
        for (AlbumID3 album : albums) items.add(HomeItem.album(album));
        adapter.setItems(items);
        section.setVisibility(View.VISIBLE);
    }

    /** Favoritos primero y después lo escuchado hace poco, como la cuadrícula de Spotify. */
    private void updateQuickAccess(@Nullable List<AlbumID3> recent) {
        List<HomeItem> items = new ArrayList<>();
        items.add(HomeItem.favorites(getString(R.string.library_title_favorites)));
        if (recent != null) {
            for (AlbumID3 album : recent) {
                if (items.size() >= HomeViewModel.QUICK_ACCESS_ALBUMS + 1) break;
                items.add(HomeItem.album(album));
            }
        }
        quickAccessAdapter.setItems(items);
    }

    /**
     * Mezcla de favoritos, descubrimiento y una radio por cada artista de los álbumes más
     * escuchados (y, si faltan, de los escuchados hace poco).
     */
    private void updateMixes() {
        List<HomeItem> items = new ArrayList<>();
        items.add(HomeItem.mix(HomeItem.Kind.MIX_FAVORITES,
                getString(R.string.home_mix_favorites_title), getString(R.string.home_mix_favorites_subtitle)));
        items.add(HomeItem.mix(HomeItem.Kind.MIX_DISCOVERY,
                getString(R.string.home_mix_discovery_title), getString(R.string.home_mix_discovery_subtitle)));

        Set<String> seen = new LinkedHashSet<>();
        List<List<AlbumID3>> sources = new ArrayList<>();
        sources.add(homeViewModel.getFrequentAlbums().getValue());
        sources.add(homeViewModel.getRecentAlbums().getValue());
        for (List<AlbumID3> source : sources) {
            if (source == null) continue;
            for (AlbumID3 album : source) {
                if (seen.size() >= MAX_ARTIST_MIXES) break;
                String artistId = album.getArtistId();
                if (artistId == null || artistId.isEmpty()) continue;
                // Los recopilatorios no son de un artista: su radio no tendría sentido.
                if (Boolean.TRUE.equals(album.isCompilation()) || SimilarRadio.isVariousArtists(album.getArtist())) continue;
                if (!seen.add(artistId)) continue;
                String artist = album.getArtist() != null ? album.getArtist() : "";
                items.add(HomeItem.artistMix(
                        getString(R.string.home_mix_artist_title, artist),
                        getString(R.string.home_mix_artist_subtitle, artist),
                        album.getCoverArtId(), artistId, artist));
            }
        }
        mixesAdapter.setItems(items);
    }

    @Override
    public void onHomeItemClick(@NonNull HomeItem item) {
        switch (item.kind) {
            case FAVORITES:
                activity.navController.navigate(R.id.favoritesFragment);
                break;
            case ALBUM:
                if (item.album == null) return;
                Bundle bundle = new Bundle();
                bundle.putParcelable(Constants.ALBUM_OBJECT, item.album.strippedForNav());
                activity.navController.navigate(R.id.albumPageFragment, bundle);
                break;
            case MIX_FAVORITES:
                playOnce(new SongRepository().getStarredSongsOrEmpty(), true, item.title);
                break;
            case MIX_DISCOVERY:
                playOnce(new SongRepository().getRandomSampleOrEmpty(DISCOVERY_SIZE, null), false, item.title);
                break;
            case MIX_ARTIST:
                if (item.artistId == null) return;
                MediaManager.startSimilarRadio(mediaBrowserListenableFuture,
                        SimilarRadio.Seed.of(Constants.SeedType.ARTIST, item.artistId, item.artistId, item.artistName),
                        null,
                        null);
                activity.setBottomSheetInPeek(true);
                break;
        }
    }

    @Override
    public void onHomeItemLongClick(@NonNull HomeItem item) {
        if (item.kind != HomeItem.Kind.ALBUM || item.album == null) return;
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.ALBUM_OBJECT, item.album.strippedForNav());
        activity.navController.navigate(R.id.albumBottomSheetDialog, bundle);
    }

    /** Reproduce la lista que llega (una sola emisión), barajada si se pide. */
    private void playOnce(LiveData<List<Child>> source, boolean shuffle, String title) {
        source.observe(getViewLifecycleOwner(), new Observer<List<Child>>() {
            @Override
            public void onChanged(List<Child> songs) {
                source.removeObserver(this);
                List<Child> playable = songs != null ? new ArrayList<>(songs) : new ArrayList<>();
                MusicUtil.ratingFilter(playable);
                if (playable.isEmpty()) {
                    showNothingToPlay();
                    return;
                }
                if (shuffle) Collections.shuffle(playable);
                MediaManager.startQueue(mediaBrowserListenableFuture, playable, 0, title);
                activity.setBottomSheetInPeek(true);
            }
        });
    }

    private void showNothingToPlay() {
        if (getContext() != null) Toast.makeText(getContext(), R.string.home_mix_empty, Toast.LENGTH_SHORT).show();
    }
}
