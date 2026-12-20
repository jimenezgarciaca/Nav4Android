package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.content.ComponentName
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import com.google.android.material.appbar.MaterialToolbar
import com.google.common.util.concurrent.ListenableFuture
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.databinding.FragmentDownloadBinding
import io.github.jimenezgarciaca.nav4android.service.MediaManager
import io.github.jimenezgarciaca.nav4android.service.MediaService
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.download.DownloadActions
import io.github.jimenezgarciaca.nav4android.ui.download.DownloadEntry
import io.github.jimenezgarciaca.nav4android.ui.download.DownloadGroup
import io.github.jimenezgarciaca.nav4android.ui.download.DownloadScreen
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.viewmodel.DownloadViewModel
import kotlinx.coroutines.launch

/** Descargas (R3, propuesta A) en Compose. */
@UnstableApi
class DownloadFragment : Fragment(), DownloadActions {
    private val activity get() = requireActivity() as MainActivity
    private lateinit var downloadViewModel: DownloadViewModel
    private var mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>? = null

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // La misma ruta que Ajustes, para que ambos dejen el mismo modo.
            DownloadUtil.useDownloadDirectory(requireContext(), uri)
            Toast.makeText(requireContext(), R.string.settings_download_folder_set, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        downloadViewModel = ViewModelProvider(requireActivity())[DownloadViewModel::class.java]
        val binding = FragmentDownloadBinding.inflate(inflater, container, false)
        binding.downloadComposeView.apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val state by downloadViewModel.state.collectAsState()
                ScreenTheme { DownloadScreen(state, this@DownloadFragment) }
            }
        }
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        activity.setSupportActionBar(toolbar)
        activity.navigationController.setHamburgerMenuForLandscape(activity, toolbar)
        toolbar.overflowIcon?.setTint(resources.getColor(R.color.titleTextColor, null))

        // "Atrás" cierra el grupo abierto; con el reproductor desplegado, primero lo pliega.
        val back = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (activity.isBottomSheetExpanded) activity.collapseBottomSheetDelayed() else downloadViewModel.back()
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { downloadViewModel.state.collect { back.isEnabled = it.path.isNotEmpty() } }
                launch { downloadViewModel.refreshResult.collect(::showRefreshResult) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        mediaBrowserListenableFuture = MediaBrowser.Builder(
            requireContext(),
            SessionToken(requireContext(), ComponentName(requireContext(), MediaService::class.java)),
        ).buildAsync()
        activity.toggleBottomNavigationBarVisibilityOnOrientationChange()
        activity.setBottomSheetVisibility(true)
    }

    override fun onStop() {
        mediaBrowserListenableFuture?.let { MediaBrowser.releaseFuture(it) }
        super.onStop()
    }

    override fun onGroup(group: DownloadGroup) = downloadViewModel.setGroup(group)
    override fun onOpen(entry: DownloadEntry) = downloadViewModel.open(entry)
    override fun onBack() {
        downloadViewModel.back()
    }

    override fun onEntryOptions(entry: DownloadEntry) {
        val bundle = Bundle().apply {
            putParcelableArrayList(Constants.DOWNLOAD_GROUP, ArrayList(entry.songs))
            putString(Constants.DOWNLOAD_GROUP_TITLE, entry.title)
            putString(Constants.DOWNLOAD_GROUP_SUBTITLE,
                resources.getQuantityString(R.plurals.page_tracks_count, entry.songs.size, entry.songs.size))
        }
        activity.navController.navigate(R.id.downloadBottomSheetDialog, bundle)
    }

    override fun onPlay(shuffle: Boolean) {
        val songs = ArrayList(downloadViewModel.currentSongs())
        if (songs.isEmpty()) return
        if (shuffle) songs.shuffle()
        val title = downloadViewModel.state.value.path.lastOrNull()?.title ?: getString(R.string.download_title_section)
        MediaManager.startQueue(mediaBrowserListenableFuture, songs, 0, title)
        activity.setBottomSheetInPeek(true)
    }

    override fun onPlaySong(songs: List<Child>, index: Int) {
        MediaManager.startQueue(
            mediaBrowserListenableFuture,
            ArrayList(MusicUtil.limitPlayableMedia(songs, index)),
            MusicUtil.getPlayableMediaPosition(songs, index),
        )
        activity.setBottomSheetInPeek(true)
    }

    override fun onSongOptions(song: Child, index: Int) {
        val bundle = Bundle().apply {
            putParcelable(Constants.TRACK_OBJECT, song)
            putInt(Constants.ITEM_POSITION, index)
        }
        activity.navController.navigate(R.id.songBottomSheetDialog, bundle)
    }

    override fun onRefresh() = downloadViewModel.refreshExternalDownloads()

    override fun onPickFolder() {
        runCatching { pickFolder.launch(null) }
            .onFailure { Toast.makeText(requireContext(), R.string.download_refresh_no_directory, Toast.LENGTH_SHORT).show() }
    }

    private fun showRefreshResult(count: Int) {
        val context = context ?: return
        val text = when {
            count < 0 -> getString(R.string.download_refresh_no_directory)
            count == 0 -> getString(R.string.download_refresh_no_changes)
            else -> resources.getQuantityString(R.plurals.download_refresh_removed, count, count)
        }
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }
}
