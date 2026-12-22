package io.github.jimenezgarciaca.nav4android.ui.dialog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.ui.nav.Overlay
import io.github.jimenezgarciaca.nav4android.util.SleepTimerManager

/**
 * Temporizador de apagado: 15, 30 o 60 minutos, o hasta acabar la canción. Con uno en marcha, su
 * estado va en el título y aparece «Cancelar temporizador». Actúa directamente sobre
 * SleepTimerManager; el reproductor refresca su etiqueta con cada tic.
 */
@UnstableApi
class SleepTimerDialog : Overlay() {
    @Composable
    override fun Content() {
        val timer = SleepTimerManager.getInstance()
        val labels = stringArrayResource(R.array.sleep_timer_duration_labels)
        val title = when {
            !timer.isActive -> stringResource(R.string.sleep_timer_dialog_title)
            timer.isEndOfTrack -> stringResource(R.string.sleep_timer_dialog_end_of_track_active)
            else -> stringResource(R.string.sleep_timer_dialog_active_message, timer.remainingFormatted)
        }
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(title) },
            text = {
                Column {
                    labels.forEachIndexed { index, label ->
                        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth()
                            .clickable {
                                val minutes = MINUTE_VALUES.getOrNull(index)
                                if (minutes == null) timer.startEndOfTrack() else timer.startTimer(minutes)
                                dismiss()
                            }
                            .padding(vertical = 14.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = ::dismiss) { Text(stringResource(R.string.sleep_timer_dialog_close)) } },
            dismissButton = if (timer.isActive) {
                { TextButton(onClick = { timer.cancelTimer(); dismiss() }) { Text(stringResource(R.string.sleep_timer_dialog_cancel_timer)) } }
            } else null,
        )
    }

    private companion object {
        // En el orden de R.array.sleep_timer_duration_labels; la última opción, sin valor, es
        // "hasta acabar la canción".
        val MINUTE_VALUES = listOf(15, 30, 60)
    }
}
