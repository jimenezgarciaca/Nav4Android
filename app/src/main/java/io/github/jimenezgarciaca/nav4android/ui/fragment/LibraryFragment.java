package io.github.jimenezgarciaca.nav4android.ui.fragment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.DrawableRes;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.LinearLayoutManager;

import io.github.jimenezgarciaca.nav4android.R;
import io.github.jimenezgarciaca.nav4android.databinding.FragmentLibraryBinding;
import io.github.jimenezgarciaca.nav4android.databinding.ItemLibrarySectionBinding;
import io.github.jimenezgarciaca.nav4android.interfaces.ClickCallback;
import io.github.jimenezgarciaca.nav4android.navigation.NavigationController;
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity;
import io.github.jimenezgarciaca.nav4android.ui.adapter.PlaylistHorizontalAdapter;
import io.github.jimenezgarciaca.nav4android.util.Constants;
import io.github.jimenezgarciaca.nav4android.viewmodel.LibraryViewModel;
import com.google.android.material.appbar.MaterialToolbar;

import java.util.Objects;

/**
 * Biblioteca: acceso a todas las secciones (Álbumes, Artistas, Géneros, Playlists, Favoritos,
 * Aleatorio y Descargas) y, debajo, a cada playlist.
 */
@UnstableApi
public class LibraryFragment extends Fragment implements ClickCallback {
    private static final String TAG = "LibraryFragment";

    private FragmentLibraryBinding bind;
    private MainActivity activity;
    private NavigationController navigationController;
    private LibraryViewModel libraryViewModel;

    private PlaylistHorizontalAdapter playlistHorizontalAdapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();
        navigationController = activity.getNavigationController();

        bind = FragmentLibraryBinding.inflate(inflater, container, false);
        libraryViewModel = new ViewModelProvider(requireActivity()).get(LibraryViewModel.class);
        return bind.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        initAppBar();
        initSections();
        initPlaylistView();
        initSwipeToRefresh();
    }

    @Override
    public void onStart() {
        super.onStart();
        activity.toggleBottomNavigationBarVisibilityOnOrientationChange();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void initAppBar() {
        MaterialToolbar materialToolbar = bind.getRoot().findViewById(R.id.toolbar);

        activity.setSupportActionBar(materialToolbar);
        navigationController.setHamburgerMenuForLandscape(activity, materialToolbar);

        Objects.requireNonNull(materialToolbar.getOverflowIcon()).setTint(requireContext().getResources().getColor(R.color.titleTextColor, null));
    }

    private void initSections() {
        section(bind.libraryAlbums, R.drawable.ic_albums, R.string.library_title_album, R.id.albumCatalogueFragment, null);
        section(bind.libraryArtists, R.drawable.ic_artists, R.string.library_title_artist, R.id.artistCatalogueFragment, null);
        section(bind.libraryGenres, R.drawable.ic_genres, R.string.library_title_genre, R.id.genreCatalogueFragment, null);

        Bundle allPlaylists = new Bundle();
        allPlaylists.putString(Constants.PLAYLIST_ALL, Constants.PLAYLIST_ALL);
        section(bind.libraryPlaylists, R.drawable.ic_playlist, R.string.library_title_playlist, R.id.playlistCatalogueFragment, allPlaylists);

        section(bind.libraryFavorites, R.drawable.ic_favorites_outlined, R.string.library_title_favorites, R.id.favoritesFragment, null);
        section(bind.libraryRandom, R.drawable.ic_shuffle, R.string.library_title_random, R.id.randomSongsFragment, null);
        section(bind.libraryDownloads, R.drawable.ic_play_for_work, R.string.menu_download_label, R.id.downloadFragment, null);
    }

    private void section(ItemLibrarySectionBinding row, @DrawableRes int icon, @StringRes int title,
                         @IdRes int destination, @Nullable Bundle args) {
        row.sectionIcon.setImageResource(icon);
        row.sectionTitle.setText(title);
        row.getRoot().setOnClickListener(v -> activity.navController.navigate(destination, args));
    }

    private void initPlaylistView() {
        bind.playlistRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));

        playlistHorizontalAdapter = new PlaylistHorizontalAdapter(this);
        bind.playlistRecyclerView.setAdapter(playlistHorizontalAdapter);
        libraryViewModel.getAllPlaylists().observe(getViewLifecycleOwner(), playlists -> {
            if (bind == null || playlists == null) return;
            bind.libraryYourPlaylistsTitle.setVisibility(playlists.isEmpty() ? View.GONE : View.VISIBLE);
            playlistHorizontalAdapter.setItems(playlists);
        });
    }

    private void initSwipeToRefresh() {
        bind.swipeLibraryToRefresh.setOnRefreshListener(() -> {
            libraryViewModel.refreshAllPlaylists(getViewLifecycleOwner());
            bind.swipeLibraryToRefresh.setRefreshing(false);
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        // Una playlist creada o editada en otra pantalla aparece al volver.
        if (bind != null) libraryViewModel.refreshAllPlaylists(getViewLifecycleOwner());
    }

    @Override
    public void onPlaylistClick(Bundle bundle) {
        Navigation.findNavController(requireView()).navigate(R.id.playlistPageFragment, bundle);
    }

    @Override
    public void onPlaylistLongClick(Bundle bundle) {
        Navigation.findNavController(requireView()).navigate(R.id.playlistRowBottomSheetDialog, bundle);
    }
}
