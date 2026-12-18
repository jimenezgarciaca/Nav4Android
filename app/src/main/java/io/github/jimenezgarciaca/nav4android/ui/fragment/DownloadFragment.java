package io.github.jimenezgarciaca.nav4android.ui.fragment;

import android.content.ComponentName;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionToken;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.LinearLayoutManager;

import io.github.jimenezgarciaca.nav4android.R;
import io.github.jimenezgarciaca.nav4android.databinding.FragmentDownloadBinding;
import io.github.jimenezgarciaca.nav4android.interfaces.ClickCallback;
import io.github.jimenezgarciaca.nav4android.model.DownloadStack;
import io.github.jimenezgarciaca.nav4android.navigation.NavigationController;
import io.github.jimenezgarciaca.nav4android.service.MediaManager;
import io.github.jimenezgarciaca.nav4android.service.MediaService;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity;
import io.github.jimenezgarciaca.nav4android.ui.adapter.DownloadHorizontalAdapter;
import io.github.jimenezgarciaca.nav4android.util.Constants;
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil;
import io.github.jimenezgarciaca.nav4android.util.Preferences;
import io.github.jimenezgarciaca.nav4android.viewmodel.DownloadViewModel;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.common.util.concurrent.ListenableFuture;

import android.content.Intent;
import android.app.Activity;
import android.net.Uri;
import android.widget.Toast;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

@UnstableApi
public class DownloadFragment extends Fragment implements ClickCallback {
    private static final String TAG = "DownloadFragment";
    private static final int REQUEST_CODE_PICK_DIRECTORY = 1002;

    private FragmentDownloadBinding bind;
    private MainActivity activity;
    private NavigationController navigationController;

    private DownloadViewModel downloadViewModel;

    private DownloadHorizontalAdapter downloadHorizontalAdapter;

    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    private MaterialToolbar materialToolbar;

    private List<Child> downloadedSongs;
    private OnBackPressedCallback backCallback;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();
        navigationController = activity.getNavigationController();

        bind = FragmentDownloadBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        downloadViewModel = new ViewModelProvider(requireActivity()).get(DownloadViewModel.class);

        return view;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        initAppBar();
        initDownloadedView();
    }

    @Override
    public void onStart() {
        super.onStart();

        initializeMediaBrowser();
        activity.toggleBottomNavigationBarVisibilityOnOrientationChange();
        activity.setBottomSheetVisibility(true);
    }

    @Override
    public void onStop() {
        releaseMediaBrowser();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void initAppBar() {
        materialToolbar = bind.getRoot().findViewById(R.id.toolbar);

        activity.setSupportActionBar(materialToolbar);
        navigationController.setHamburgerMenuForLandscape(activity, materialToolbar);

        Objects.requireNonNull(materialToolbar.getOverflowIcon()).setTint(requireContext().getResources().getColor(R.color.titleTextColor, null));
    }

    private void initDownloadedView() {
        bind.downloadedRecyclerView.setHasFixedSize(true);
        bind.downloadedRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));

        downloadHorizontalAdapter = new DownloadHorizontalAdapter(this);
        bind.downloadedRecyclerView.setAdapter(downloadHorizontalAdapter);
        bind.downloadFastScrollbar.setViewsToUse(R.layout.layout_fast_scrollbar, R.id.fastscroller_bubble, R.id.fastscroller_handle);
        bind.downloadFastScrollbar.setRecyclerView(bind.downloadedRecyclerView);

        // Un solo callback, activo solo con más de un nivel: antes cada cambio de la tabla añadía
        // otro, y le quitaban el "atrás" a la navegación y al reproductor desplegado.
        backCallback = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                if (activity.isBottomSheetExpanded()) {
                    activity.collapseBottomSheetDelayed();
                } else {
                    downloadViewModel.popViewStack();
                }
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), backCallback);

        downloadViewModel.getDownloadedTracks(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), songs -> {
            if (songs == null || bind == null) return;

            downloadedSongs = songs;
            if (songs.isEmpty()) {
                bind.emptyDownloadLayout.setVisibility(View.VISIBLE);
                bind.downloadDownloadedSector.setVisibility(View.GONE);
                bind.downloadedGroupByImageView.setVisibility(View.GONE);
                bind.downloadFastScrollbar.setVisibility(View.GONE);
            } else {
                bind.emptyDownloadLayout.setVisibility(View.GONE);
                bind.downloadDownloadedSector.setVisibility(View.VISIBLE);
                bind.downloadedGroupByImageView.setVisibility(View.VISIBLE);

                showLevel(downloadViewModel.getViewStack().getValue());
            }

            bind.loadingProgressBar.setVisibility(View.GONE);
        });

        // Se observa una vez; antes se añadía un observador nuevo con cada cambio de la tabla.
        downloadViewModel.getViewStack().observe(getViewLifecycleOwner(), stack -> {
            if (bind == null || stack == null) return;

            backCallback.setEnabled(stack.size() > 1);
            showLevel(stack);
            bind.downloadedRecyclerView.scrollToPosition(0);
        });

        downloadViewModel.getRefreshResult().observe(getViewLifecycleOwner(), count -> {
            if (count == null || bind == null) {
                return;
            }

            if (count == -1) {
                Toast.makeText(requireContext(), R.string.download_refresh_no_directory, Toast.LENGTH_SHORT).show();
            } else if (count == 0) {
                Toast.makeText(requireContext(), R.string.download_refresh_no_changes, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(
                        requireContext(),
                        getResources().getQuantityString(R.plurals.download_refresh_removed, count, count),
                        Toast.LENGTH_SHORT
                ).show();
            }
        });

        bind.downloadedGroupByImageView.setOnClickListener(view -> showPopupMenu(view, R.menu.download_popup_menu));
        bind.downloadedGoBackImageView.setOnClickListener(view -> downloadViewModel.popViewStack());
        bind.downloadedRefreshImageView.setOnClickListener(view -> downloadViewModel.refreshExternalDownloads());
        setupShuffleButton();
    }

    private void showLevel(@Nullable List<DownloadStack> stack) {
        if (bind == null || stack == null || stack.isEmpty() || downloadedSongs == null || downloadedSongs.isEmpty()) {
            return;
        }

        DownloadStack lastLevel = stack.get(stack.size() - 1);

        switch (lastLevel.getId()) {
            case Constants.DOWNLOAD_TYPE_TRACK:
            case Constants.DOWNLOAD_TYPE_ALBUM:
            case Constants.DOWNLOAD_TYPE_GENRE:
            case Constants.DOWNLOAD_TYPE_YEAR:
            case Constants.DOWNLOAD_TYPE_PLAYLIST:
                downloadHorizontalAdapter.setItems(Constants.DOWNLOAD_TYPE_TRACK, lastLevel.getId(), lastLevel.getView(), downloadedSongs);
                break;
            case Constants.DOWNLOAD_TYPE_ARTIST:
                downloadHorizontalAdapter.setItems(Constants.DOWNLOAD_TYPE_ALBUM, lastLevel.getId(), lastLevel.getView(), downloadedSongs);
                break;
        }

        bind.downloadFastScrollbar.setVisibility(downloadHorizontalAdapter.getItemCount() > 1 ? View.VISIBLE : View.GONE);
        bind.downloadedGoBackImageView.setVisibility(stack.size() > 1 ? View.VISIBLE : View.GONE);
    }

    private void setupShuffleButton() {
        bind.shuffleDownloadedTextViewClickable.setOnClickListener(view -> {
            List<Child> songs = downloadHorizontalAdapter.getShuffling();

            if (songs != null && !songs.isEmpty()) {
                Collections.shuffle(songs);
                MediaManager.startQueue(mediaBrowserListenableFuture, songs, 0);
                activity.setBottomSheetInPeek(true);
            }
        });
    }

    private void showPopupMenu(View view, int menuResource) {
        PopupMenu popup = new PopupMenu(requireContext(), view);
        popup.getMenuInflater().inflate(menuResource, popup.getMenu());

        popup.setOnMenuItemClickListener(menuItem -> {
            if (menuItem.getItemId() == R.id.menu_download_group_by_track) {
                return setDownloadViewModel(Constants.DOWNLOAD_TYPE_TRACK);
            }

            if (menuItem.getItemId() == R.id.menu_download_group_by_album) {
                return setDownloadViewModel(Constants.DOWNLOAD_TYPE_ALBUM);
            }

            if (menuItem.getItemId() == R.id.menu_download_group_by_artist) {
                return setDownloadViewModel(Constants.DOWNLOAD_TYPE_ARTIST);
            }

            if (menuItem.getItemId() == R.id.menu_download_group_by_genre) {
                return setDownloadViewModel(Constants.DOWNLOAD_TYPE_GENRE);
            }

            if (menuItem.getItemId() == R.id.menu_download_group_by_year) {
                return setDownloadViewModel(Constants.DOWNLOAD_TYPE_YEAR);
            }

            if (menuItem.getItemId() == R.id.menu_download_group_by_playlist) {
                return setDownloadViewModel(Constants.DOWNLOAD_TYPE_PLAYLIST);
            }

            if (menuItem.getItemId() == R.id.menu_download_set_directory) {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                startActivityForResult(intent, REQUEST_CODE_PICK_DIRECTORY);
                return true;
            }

            return false;
        });
        popup.show();
    }

    private boolean setDownloadViewModel(String downloadType) {
        downloadViewModel.initViewStack(new DownloadStack(downloadType, null));
        Preferences.setDefaultDownloadViewType(downloadType);
        return true;
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = new MediaBrowser.Builder(requireContext(), new SessionToken(requireContext(), new ComponentName(requireContext(), MediaService.class))).buildAsync();
    }

    private void releaseMediaBrowser() {
        MediaBrowser.releaseFuture(mediaBrowserListenableFuture);
    }

    @Override
    public void onYearClick(Bundle bundle) {
        downloadViewModel.pushViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_YEAR, bundle.getString(Constants.DOWNLOAD_TYPE_YEAR)));
    }

    @Override
    public void onGenreClick(Bundle bundle) {
        downloadViewModel.pushViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_GENRE, bundle.getString(Constants.DOWNLOAD_TYPE_GENRE)));
    }

    @Override
    public void onArtistClick(Bundle bundle) {
        downloadViewModel.pushViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_ARTIST, bundle.getString(Constants.DOWNLOAD_TYPE_ARTIST)));
    }

    @Override
    public void onAlbumClick(Bundle bundle) {
        downloadViewModel.pushViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_ALBUM, bundle.getString(Constants.DOWNLOAD_TYPE_ALBUM)));
    }

    @Override
    public void onPlaylistClick(Bundle bundle) {
        downloadViewModel.pushViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_PLAYLIST, bundle.getString(Constants.DOWNLOAD_TYPE_PLAYLIST)));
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

    @Override
    public void onDownloadGroupLongClick(Bundle bundle) {
        Navigation.findNavController(requireView()).navigate(R.id.downloadBottomSheetDialog, bundle);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE_PICK_DIRECTORY && resultCode == Activity.RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                // La misma ruta que Ajustes, para que ambos dejen el mismo modo.
                DownloadUtil.useDownloadDirectory(requireContext(), uri);
                Toast.makeText(requireContext(), R.string.settings_download_folder_set, Toast.LENGTH_SHORT).show();
            }
        }
    }
}
