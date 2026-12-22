package io.github.jimenezgarciaca.nav4android.ui.dialog

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.ui.nav.Overlay
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences

/** Aviso de optimización de batería: se muestra una sola vez. */
@UnstableApi
class BatteryOptimizationDialog : Overlay() {
    @Composable
    override fun Content() {
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(stringResource(R.string.activity_battery_optimizations_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.activity_battery_optimizations_summary))
                    Text(stringResource(R.string.activity_battery_optimizations_conclusion), Modifier.padding(top = 12.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = { dismiss(); openPowerSettings() }) { Text(stringResource(R.string.battery_optimization_positive_button)) }
            },
            dismissButton = {
                TextButton(onClick = { Preferences.dontAskForOptimization(); dismiss() }) { Text(stringResource(R.string.battery_optimization_neutral_button)) }
                TextButton(onClick = ::dismiss) { Text(stringResource(R.string.battery_optimization_negative_button)) }
            },
        )
    }

    private fun openPowerSettings() {
        runCatching {
            main.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** Borrar todo lo descargado. */
@UnstableApi
class DeleteDownloadStorageDialog : Overlay() {
    @Composable
    override fun Content() {
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(stringResource(R.string.delete_download_storage_dialog_title)) },
            text = { Text(stringResource(R.string.delete_download_storage_dialog_summary)) },
            confirmButton = {
                TextButton(onClick = {
                    val context = main.applicationContext
                    Thread { DownloadUtil.getDownloadTracker(context).removeAll() }.start()
                    dismiss()
                }) { Text(stringResource(R.string.delete_download_storage_dialog_positive_button)) }
            },
            dismissButton = {
                TextButton(onClick = ::dismiss) { Text(stringResource(R.string.delete_download_storage_dialog_negative_button)) }
            },
        )
    }
}

/** Servidor inaccesible: no se cierra tocando fuera ni con «Atrás». */
@UnstableApi
class ServerUnreachableDialog : Overlay() {
    @Composable
    override fun Content() {
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text(stringResource(R.string.server_unreachable_dialog_title)) },
            text = { Text(stringResource(R.string.server_unreachable_dialog_summary)) },
            confirmButton = {
                TextButton(onClick = { Preferences.setServerUnreachableDatetime(); dismiss() }) {
                    Text(stringResource(R.string.server_unreachable_dialog_positive_button))
                }
            },
            dismissButton = {
                TextButton(onClick = { dismiss(); main.quit() }) { Text(stringResource(R.string.server_unreachable_dialog_neutral_button)) }
                // Cancelar también guarda la hora: si no, el aviso volvía en el siguiente ping.
                TextButton(onClick = { Preferences.setServerUnreachableDatetime(); dismiss() }) {
                    Text(stringResource(R.string.server_unreachable_dialog_negative_button))
                }
            },
        )
    }
}
