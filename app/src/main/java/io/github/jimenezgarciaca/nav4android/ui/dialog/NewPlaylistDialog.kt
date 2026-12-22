package io.github.jimenezgarciaca.nav4android.ui.dialog

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.ui.nav.Overlay
import io.github.jimenezgarciaca.nav4android.util.Constants

/**
 * Crea en el servidor una lista nueva con las canciones recibidas. Es lo único que la app cambia
 * de las listas además de añadirles canciones: no se renombran, reordenan ni borran (21 dic 2026).
 */
@UnstableApi
class NewPlaylistDialog : Overlay() {
    private var name by mutableStateOf("")
    private var showError by mutableStateOf(false)
    private var saving by mutableStateOf(false)

    @Composable
    override fun Content() {
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(stringResource(R.string.playlist_details_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; showError = false },
                    label = { Text(stringResource(R.string.playlist_editor_dialog_hint_name)) },
                    singleLine = true,
                    isError = showError,
                    supportingText = if (showError) { { Text(stringResource(R.string.error_required)) } } else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = ::create, enabled = !saving) { Text(stringResource(R.string.playlist_editor_dialog_positive_button)) }
            },
            dismissButton = {
                TextButton(onClick = ::dismiss) { Text(stringResource(R.string.playlist_editor_dialog_negative_button)) }
            },
        )
    }

    private fun create() {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            showError = true
            return
        }
        saving = true
        val songs = arguments?.getParcelableArrayList<Child>(Constants.TRACKS_OBJECT).orEmpty()
        // El aviso usa el contexto de la aplicación: puede llegar con la actividad ya cerrada.
        appContext = main.applicationContext
        PlaylistRepository().createPlaylist(null, trimmed, ArrayList(songs.map { it.id }), object : PlaylistRepository.PlaylistActionCallback {
            override fun onSuccess() = done(R.string.playlist_editor_dialog_action_save_success, close = true)
            override fun onFailure() = done(R.string.playlist_editor_dialog_action_save_failure, close = false)
        })
    }

    private var appContext: android.content.Context? = null

    private fun done(message: Int, close: Boolean) {
        val context = appContext ?: return
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            saving = false
            if (close) dismiss()
        }
    }
}
