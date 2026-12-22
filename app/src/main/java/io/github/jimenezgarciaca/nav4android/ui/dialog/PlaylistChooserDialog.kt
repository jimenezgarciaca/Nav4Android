package io.github.jimenezgarciaca.nav4android.ui.dialog

import android.app.Dialog
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.media3.common.util.UnstableApi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.Preferences

/**
 * «A una lista»: un diálogo con las listas del servidor; un toque añade. «Crear» abre la lista nueva.
 * Sin Compose (22 dic 2026): con Compose dentro del diálogo la app se cerraba al abrirlo.
 */
@UnstableApi
class PlaylistChooserDialog : DialogFragment() {
    private val repository = PlaylistRepository()
    private var playlists: List<Playlist> = emptyList()
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var live: LiveData<List<Playlist>>

    private val songs: ArrayList<Child>
        get() = requireArguments().getParcelableArrayList<Child>(Constants.TRACKS_OBJECT) ?: arrayListOf()

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        adapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, ArrayList())
        repository.refreshAllPlaylists()
        live = repository.getSortedPlaylists(Preferences.getHomeSortPlaylists())
        live.observe(this) { list ->
            playlists = list.orEmpty()
            adapter.clear()
            // Sin listas, una sola fila con el aviso; tocarla no hace nada (no hay lista en esa posición).
            adapter.addAll(if (playlists.isEmpty()) listOf(getString(R.string.playlist_chooser_dialog_empty)) else playlists.map { it.name.orEmpty() })
        }
        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.playlist_chooser_dialog_title)
            .setAdapter(adapter) { _, which -> playlists.getOrNull(which)?.let(::addTo) }
            .setNeutralButton(R.string.playlist_chooser_dialog_create_button) { _, _ -> createNew() }
            .setNegativeButton(R.string.playlist_chooser_dialog_cancel_button, null)
            .create()
    }

    private fun createNew() {
        val activity = activity ?: return
        NewPlaylistDialog().apply { arguments = Bundle().apply { putParcelableArrayList(Constants.TRACKS_OBJECT, songs) } }
            .show(activity.supportFragmentManager, null)
    }

    private fun addTo(p: Playlist) {
        val activity = requireActivity()
        val appContext = activity.applicationContext
        val ids = songs.map { it.id }
        if (ids.isEmpty()) {
            Toast.makeText(appContext, R.string.playlist_chooser_dialog_toast_add_failure, Toast.LENGTH_SHORT).show()
            return
        }
        fun toast(text: String) = activity.runOnUiThread { Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show() }
        val callback = object : PlaylistRepository.AddToPlaylistCallback {
            override fun onSuccess() = toast(appContext.getString(R.string.playlist_chooser_dialog_toast_add_success, p.name.orEmpty()))
            override fun onFailure() = toast(appContext.getString(R.string.playlist_chooser_dialog_toast_add_failure))
            override fun onAllSkipped() = toast(appContext.getString(R.string.playlist_chooser_dialog_toast_all_skipped))
        }
        if (Preferences.allowPlaylistDuplicates()) {
            repository.addSongToPlaylist(p.id, ArrayList(ids), null, callback)
            return
        }
        // Sin duplicados: se quitan las que ya están. Observa la actividad: el diálogo ya se cierra.
        val current = repository.getPlaylistSongs(p.id)
        current.observe(activity, object : Observer<List<Child>?> {
            override fun onChanged(value: List<Child>?) {
                current.removeObserver(this)
                val present = value.orEmpty().mapTo(HashSet()) { it.id }
                repository.addSongToPlaylist(p.id, ArrayList(ids.filter { it !in present }), null, callback)
            }
        })
    }
}
