package io.github.jimenezgarciaca.nav4android.ui.dialog

import android.app.Dialog
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.databinding.DialogPlaylistEditorBinding
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.util.Constants

/**
 * Crea en el servidor una lista nueva con las canciones recibidas. Es lo único que la app cambia
 * de las listas además de añadirles canciones: no se renombran, reordenan ni borran (21 dic 2026).
 */
class NewPlaylistDialog : DialogFragment() {
    private var bind: DialogPlaylistEditorBinding? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val b = DialogPlaylistEditorBinding.inflate(layoutInflater)
        bind = b
        return MaterialAlertDialogBuilder(requireActivity())
            .setView(b.root)
            .setTitle(R.string.playlist_details_dialog_title)
            .setPositiveButton(R.string.playlist_editor_dialog_positive_button, null)
            .setNegativeButton(R.string.playlist_editor_dialog_negative_button) { d, _ -> d.cancel() }
            .create()
    }

    override fun onStart() {
        super.onStart()
        val dialog = dialog as? AlertDialog ?: return
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { create() }
    }

    override fun onDestroyView() {
        bind = null
        super.onDestroyView()
    }

    private fun create() {
        val b = bind ?: return
        val name = b.playlistNameTextView.text?.toString()?.trim().orEmpty()
        if (name.isEmpty()) {
            b.playlistNameTextView.error = getString(R.string.error_required)
            return
        }
        val songs = requireArguments().getParcelableArrayList<Child>(Constants.TRACKS_OBJECT).orEmpty()
        val appContext = requireContext().applicationContext
        PlaylistRepository().createPlaylist(null, name, ArrayList(songs.map { it.id }), object : PlaylistRepository.PlaylistActionCallback {
            override fun onSuccess() = done(appContext, R.string.playlist_editor_dialog_action_save_success, dismissAfter = true)
            override fun onFailure() = done(appContext, R.string.playlist_editor_dialog_action_save_failure, dismissAfter = false)
        })
    }

    private fun done(appContext: android.content.Context, message: Int, dismissAfter: Boolean) {
        val activity = activity ?: return Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        activity.runOnUiThread {
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
            if (dismissAfter && isAdded) dismiss()
        }
    }
}
