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
import androidx.fragment.app.Fragment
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
class HomeTabRadioFragment : Fragment(), StationsActions {
    private val activity get() = requireActivity() as MainActivity
    private lateinit var radioViewModel: RadioViewModel
    private var browserFuture: ListenableFuture<MediaBrowser>? = null
    private var refreshing by mutableStateOf(false)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        radioViewModel = ViewModelProvider(requireActivity())[RadioViewModel::class.java]
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val live = radioViewModel.getInternetRadioStations(viewLifecycleOwner)
        live.observe(viewLifecycleOwner) { refreshing = false }
        (view as ComposeView).setContent {
            val stations by live.observeAsState()
            ScreenTheme { StationsScreen(stations, refreshing, this@HomeTabRadioFragment) }
        }
        // El editor avisa de cada alta, cambio o borrado ya confirmado, también si se ha recreado al girar.
        activity.supportFragmentManager.setFragmentResultListener(RadioEditorDialog.RESULT_KEY, viewLifecycleOwner) { _, _ ->
            radioViewModel.refreshInternetRadioStations(viewLifecycleOwner)
        }
    }

    override fun onStart() {
        super.onStart()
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
        view?.postDelayed({ refreshing = false }, 5_000)
    }
}
