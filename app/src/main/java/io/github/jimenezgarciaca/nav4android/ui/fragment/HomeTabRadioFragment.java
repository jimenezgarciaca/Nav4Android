package io.github.jimenezgarciaca.nav4android.ui.fragment;

import android.content.ComponentName;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionToken;
import androidx.recyclerview.widget.LinearLayoutManager;

import io.github.jimenezgarciaca.nav4android.databinding.FragmentHomeTabRadioBinding;
import io.github.jimenezgarciaca.nav4android.interfaces.ClickCallback;
import io.github.jimenezgarciaca.nav4android.service.MediaManager;
import io.github.jimenezgarciaca.nav4android.service.MediaService;
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity;
import io.github.jimenezgarciaca.nav4android.ui.adapter.InternetRadioStationAdapter;
import io.github.jimenezgarciaca.nav4android.ui.dialog.RadioEditorDialog;
import io.github.jimenezgarciaca.nav4android.util.Constants;
import io.github.jimenezgarciaca.nav4android.viewmodel.RadioViewModel;
import com.google.common.util.concurrent.ListenableFuture;

@UnstableApi
public class HomeTabRadioFragment extends Fragment implements ClickCallback {
    private static final String TAG = "HomeTabRadioFragment";

    private FragmentHomeTabRadioBinding bind;
    private MainActivity activity;
    private RadioViewModel radioViewModel;

    private InternetRadioStationAdapter internetRadioStationAdapter;

    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentHomeTabRadioBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        radioViewModel = new ViewModelProvider(requireActivity()).get(RadioViewModel.class);

        return view;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        init();
        initRadioStationView();
    }

    @Override
    public void onStart() {
        super.onStart();

        initializeMediaBrowser();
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

    private void init() {
        bind.internetRadioStationPreTextView.setOnClickListener(v -> {
            RadioEditorDialog dialog = new RadioEditorDialog();
            dialog.show(activity.getSupportFragmentManager(), null);
        });

        bind.internetRadioStationTitleTextView.setOnLongClickListener(v -> {
            radioViewModel.getInternetRadioStations(getViewLifecycleOwner());
            return true;
        });

        // El editor avisa de cada alta, cambio o borrado ya confirmado, también si se ha
        // recreado al girar; el aviso solo llega con esta vista viva.
        activity.getSupportFragmentManager().setFragmentResultListener(RadioEditorDialog.RESULT_KEY, getViewLifecycleOwner(),
                (key, result) -> radioViewModel.refreshInternetRadioStations(getViewLifecycleOwner()));
    }

    private void initRadioStationView() {
        bind.internetRadioStationRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.internetRadioStationRecyclerView.setHasFixedSize(true);

        internetRadioStationAdapter = new InternetRadioStationAdapter(this);
        bind.internetRadioStationRecyclerView.setAdapter(internetRadioStationAdapter);
        radioViewModel.getInternetRadioStations(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), internetRadioStations -> {
            if (internetRadioStations == null) {
                if (bind != null) bind.internetRadioStationRecyclerView.setVisibility(View.GONE);
                if (bind != null) bind.emptyRadioStationLayout.setVisibility(View.GONE);
            } else {
                if (bind != null)
                    bind.internetRadioStationRecyclerView.setVisibility(!internetRadioStations.isEmpty() ? View.VISIBLE : View.GONE);
                if (bind != null)
                    bind.emptyRadioStationLayout.setVisibility(internetRadioStations.isEmpty() ? View.VISIBLE : View.GONE);

                internetRadioStationAdapter.setItems(internetRadioStations);
            }
        });
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = new MediaBrowser.Builder(requireContext(), new SessionToken(requireContext(), new ComponentName(requireContext(), MediaService.class))).buildAsync();
    }

    private void releaseMediaBrowser() {
        MediaBrowser.releaseFuture(mediaBrowserListenableFuture);
    }

    @Override
    public void onInternetRadioStationClick(Bundle bundle) {
        MediaManager.startRadio(mediaBrowserListenableFuture, bundle.getParcelable(Constants.INTERNET_RADIO_STATION_OBJECT));
        activity.setBottomSheetInPeek(true);
    }

    @Override
    public void onInternetRadioStationLongClick(Bundle bundle) {
        RadioEditorDialog dialog = new RadioEditorDialog();
        dialog.setArguments(bundle);
        dialog.show(activity.getSupportFragmentManager(), null);
    }
}
