package io.github.jimenezgarciaca.nav4android.ui.dialog

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.RadioRepository
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.InternetRadioStation
import io.github.jimenezgarciaca.nav4android.ui.nav.Overlay
import io.github.jimenezgarciaca.nav4android.util.Constants
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

/**
 * Alta, cambio o borrado de una emisora en el servidor. Al añadir, «Buscar emisoras» abre el
 * directorio de Radio Browser y rellena los campos con la elegida. El diálogo solo se cierra cuando
 * el servidor confirma; un error se muestra y deja el diálogo abierto. [onChanged] avisa a la lista.
 */
@UnstableApi
class RadioEditorDialog : Overlay() {
    var onChanged: (() -> Unit)? = null

    private val repository = RadioRepository()
    private var toEdit: InternetRadioStation? = null
    private var name by mutableStateOf("")
    private var stream by mutableStateOf("")
    private var homepage by mutableStateOf("")
    private var nameError by mutableStateOf(false)
    private var streamError by mutableStateOf(false)
    private var busy by mutableStateOf(false)

    override fun onCreate(): Boolean {
        toEdit = arguments?.getParcelable(Constants.INTERNET_RADIO_STATION_OBJECT)
        toEdit?.let {
            name = it.name.orEmpty()
            stream = it.streamUrl.orEmpty()
            homepage = it.homePageUrl.orEmpty()
        }
        return true
    }

    @Composable
    override fun Content() {
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(stringResource(R.string.radio_editor_dialog_title)) },
            text = {
                Column {
                    OutlinedTextField(name, { name = it; nameError = false }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.radio_editor_dialog_hint_name)) }, isError = nameError,
                        supportingText = if (nameError) { { Text(stringResource(R.string.error_required)) } } else null)
                    OutlinedTextField(stream, { stream = it; streamError = false }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                        label = { Text(stringResource(R.string.radio_editor_dialog_hint_stream_url)) }, isError = streamError,
                        supportingText = if (streamError) { { Text(stringResource(R.string.error_required)) } } else null)
                    OutlinedTextField(homepage, { homepage = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                        label = { Text(stringResource(R.string.radio_editor_dialog_hint_homepage_url)) })
                    if (toEdit == null) {
                        TextButton(onClick = ::openSearch, modifier = Modifier.padding(top = 8.dp)) {
                            Icon(painterResource(R.drawable.ic_search), contentDescription = null)
                            Text(stringResource(R.string.radio_editor_search_directory), Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = ::save, enabled = !busy) { Text(stringResource(R.string.radio_editor_dialog_positive_button)) }
            },
            dismissButton = {
                Row {
                    // Solo se puede borrar una emisora que ya existe.
                    if (toEdit != null) {
                        TextButton(onClick = ::delete, enabled = !busy) { Text(stringResource(R.string.radio_editor_dialog_neutral_button)) }
                    }
                    TextButton(onClick = ::dismiss) { Text(stringResource(R.string.radio_editor_dialog_negative_button)) }
                }
            },
        )
    }

    private fun openSearch() {
        RadioSearchDialog().apply {
            initialQuery = name.trim()
            onPick = { picked ->
                name = picked.name.orEmpty()
                stream = (picked.urlResolved ?: picked.url).orEmpty()
                homepage = picked.homepage.orEmpty()
                nameError = false
                streamError = false
            }
        }.show(main)
    }

    private fun save() {
        val n = name.trim()
        val s = stream.trim()
        val h = homepage.trim().ifEmpty { null }
        nameError = n.isEmpty()
        streamError = !nameError && s.isEmpty()
        if (nameError || streamError) return
        val editing = toEdit
        val message = if (editing == null) R.string.radio_editor_dialog_added else R.string.radio_editor_dialog_updated
        val call = if (editing == null) repository.createInternetRadioStation(n, s, h)
        else repository.updateInternetRadioStation(editing.id, n, s, h)
        send(call, message)
    }

    private fun delete() {
        val id = toEdit?.id ?: return
        // Tras borrar basta con que la emisora desaparezca de la lista.
        send(repository.deleteInternetRadioStation(id), null)
    }

    private fun send(call: Call<ApiResponse>, successMessage: Int?) {
        busy = true
        val appContext = main.applicationContext
        call.enqueue(object : Callback<ApiResponse> {
            override fun onResponse(call: Call<ApiResponse>, response: Response<ApiResponse>) {
                busy = false
                val body = response.body()
                val error = when {
                    response.code() == 501 -> appContext.getString(R.string.radio_dialog_not_supported_snackbar)
                    !response.isSuccessful || body == null -> "HTTP error: ${response.code()}"
                    body.subsonicResponse.status == "ok" -> null
                    else -> body.subsonicResponse.error?.message
                        ?.let { if (it == "Not implemented") appContext.getString(R.string.radio_dialog_not_supported_snackbar) else it }
                        ?: "Unknown server error"
                }
                if (error != null) {
                    Toast.makeText(appContext, error, Toast.LENGTH_LONG).show()
                    return
                }
                successMessage?.let { Toast.makeText(appContext, it, Toast.LENGTH_SHORT).show() }
                onChanged?.invoke()
                dismiss()
            }

            override fun onFailure(call: Call<ApiResponse>, t: Throwable) {
                busy = false
                Toast.makeText(appContext, "Network error: ${t.message}", Toast.LENGTH_LONG).show()
            }
        })
    }
}
