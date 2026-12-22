package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.content.ComponentName
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import io.github.jimenezgarciaca.nav4android.ui.nav.Page
import io.github.jimenezgarciaca.nav4android.ui.nav.MainTopBar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.service.MediaService
import io.github.jimenezgarciaca.nav4android.subsonic.models.InternetRadioStation
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.dialog.RadioEditorDialog
import io.github.jimenezgarciaca.nav4android.ui.radio.StationsActions
import io.github.jimenezgarciaca.nav4android.ui.radio.StationsScreen
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.viewmodel.RadioViewModel

/** Emisoras (R3) en Compose. */
@UnstableApi
class HomeTabRadioFragment : Page(), StationsActions {
    private lateinit var radioViewModel: RadioViewModel
    private var browserFuture: ListenableFuture<MediaBrowser>? = null
    private var refreshing by mutableStateOf(false)

    private var live: androidx.lifecycle.LiveData<List<InternetRadioStation>?>? = null

    override fun onCreate() {
        radioViewModel = ViewModelProvider(requireActivity())[RadioViewModel::class.java]
    }

    @Composable
    override fun Content() {
        val stations by (live ?: return).observeAsState()
        Column(Modifier.fillMaxSize()) {
            MainTopBar(activity, viewLifecycleOwner, libraryScoped = false)
            Box(Modifier.weight(1f)) { StationsScreen(stations, refreshing, this@HomeTabRadioFragment) }
        }
    }

    override fun onViewCreated() {
        super.onViewCreated()
        val stations = radioViewModel.getInternetRadioStations(viewLifecycleOwner)
        live = stations
        stations.observe(viewLifecycleOwner) { refreshing = false }
        // El editor avisa de cada alta, cambio o borrado ya confirmado, también si se ha recreado al girar.
        activity.supportFragmentManager.setFragmentResultListener(RadioEditorDialog.RESULT_KEY, viewLifecycleOwner) { _, _ ->
            radioViewModel.refreshInternetRadioStations(viewLifecycleOwner)
        }
    }

    override fun onStart() {
        super.onStart()
        activity.setBottomNavigationBarVisibility(true)
        activity.setBottomSheetVisibility(true)
        browserFuture = MediaBrowser.Builder(requireContext(), SessionToken(requireContext(), ComponentName(requireContext(), MediaService::class.java))).buildAsync()
    }

    override fun onStop() {
        browserFuture?.let { MediaBrowser.releaseFuture(it) }
        super.onStop()
    }

    override fun play(station: InternetRadioStation) {
        MediaManager.startRadio(browserFuture, station)
        activity.setBottomSheetInPeek(true)
    }

    override fun edit(station: InternetRadioStation) {
        RadioEditorDialog().apply { arguments = Bundle().apply { putParcelable(Constants.INTERNET_RADIO_STATION_OBJECT, station) } }
            .show(activity.supportFragmentManager, null)
    }

    override fun add() {
        RadioEditorDialog().show(activity.supportFragmentManager, null)
    }

    override fun refresh() {
        refreshing = true
        radioViewModel.refreshInternetRadioStations(viewLifecycleOwner)
        activity.window.decorView.postDelayed({ refreshing = false }, 5_000)
    }
}
