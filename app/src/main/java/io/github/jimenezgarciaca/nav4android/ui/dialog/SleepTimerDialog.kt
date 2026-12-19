package io.github.jimenezgarciaca.nav4android.ui.dialog

import android.app.Dialog
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.util.SleepTimerManager

/**
 * Temporizador de apagado: 15, 30 o 60 minutos, o hasta acabar la canción.
 *
 * El estado del temporizador activo va en el título y no como mensaje: un diálogo de Android con
 * mensaje no muestra la lista de opciones, y con un temporizador en marcha solo quedaba "Cancelar".
 *
 * El diálogo actúa directamente sobre SleepTimerManager en vez de avisar a un oyente: así sigue
 * funcionando si Android lo recrea al girar la pantalla. El reproductor refresca su etiqueta con el
 * aviso de cada tic del temporizador.
 */
class SleepTimerDialog : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val timer = SleepTimerManager.getInstance()
        val labels = resources.getStringArray(R.array.sleep_timer_duration_labels)

        val title = when {
            !timer.isActive -> getString(R.string.sleep_timer_dialog_title)
            timer.isEndOfTrack -> getString(R.string.sleep_timer_dialog_end_of_track_active)
            else -> getString(R.string.sleep_timer_dialog_active_message, timer.remainingFormatted)
        }

        val builder = MaterialAlertDialogBuilder(requireActivity())
            .setTitle(title)
            .setItems(labels) { dialog, which ->
                val minutes = MINUTE_VALUES.getOrNull(which)
                if (minutes == null) {
                    timer.startEndOfTrack()
                } else {
                    timer.startTimer(minutes)
                }
                dialog.dismiss()
            }
            .setNegativeButton(R.string.sleep_timer_dialog_close) { dialog, _ -> dialog.cancel() }

        if (timer.isActive) {
            builder.setNeutralButton(R.string.sleep_timer_dialog_cancel_timer) { _, _ -> timer.cancelTimer() }
        }
        return builder.create()
    }

    private companion object {
        // En el orden de R.array.sleep_timer_duration_labels; la última opción, sin valor, es
        // "hasta acabar la canción".
        val MINUTE_VALUES = intArrayOf(15, 30, 60).toList()
    }
}
