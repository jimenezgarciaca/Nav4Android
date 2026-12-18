package io.github.jimenezgarciaca.nav4android.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.fragment.app.DialogFragment;
import androidx.media3.common.util.UnstableApi;

import io.github.jimenezgarciaca.nav4android.R;
import io.github.jimenezgarciaca.nav4android.databinding.DialogDownloadStorageBinding;
import io.github.jimenezgarciaca.nav4android.interfaces.DialogClickCallback;
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil;
import io.github.jimenezgarciaca.nav4android.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Elige dónde guardar las descargas. El cambio se aplica en el siguiente arranque (ver
 * DownloadUtil): el gestor de descargas de Media3 vive lo que el proceso.
 */
@OptIn(markerClass = UnstableApi.class)
public class DownloadStorageDialog extends DialogFragment {
    // Al recrearse (p. ej. al girar) no hay quien lo reciba: entonces el diálogo se cierra.
    private DialogClickCallback dialogClickCallback;

    public DownloadStorageDialog() {
    }

    public static DownloadStorageDialog newInstance(DialogClickCallback dialogClickCallback) {
        DownloadStorageDialog dialog = new DownloadStorageDialog();
        dialog.dialogClickCallback = dialogClickCallback;
        return dialog;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        DialogDownloadStorageBinding bind = DialogDownloadStorageBinding.inflate(getLayoutInflater());

        return new MaterialAlertDialogBuilder(requireContext())
                .setView(bind.getRoot())
                .setTitle(R.string.download_storage_dialog_title)
                .setPositiveButton(R.string.download_storage_external_dialog_positive_button, null)
                .setNegativeButton(R.string.download_storage_internal_dialog_negative_button, null)
                .setNeutralButton(R.string.download_storage_directory_dialog_neutral_button, null)
                .create();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (dialogClickCallback == null) {
            dismiss();
            return;
        }
        setButtonAction();
    }

    private void setButtonAction() {
        androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog) getDialog();

        if (dialog != null) {
            Button positiveButton = dialog.getButton(Dialog.BUTTON_POSITIVE);
            // Sin tarjeta SD "Externo" borraba todo y al reiniciar volvía a interno.
            positiveButton.setVisibility(DownloadUtil.getSdCardDirectory(requireContext()) != null ? View.VISIBLE : View.GONE);
            positiveButton.setOnClickListener(v -> {
                choose(1, dialogClickCallback::onPositiveClick);
                dialog.dismiss();
            });

            Button negativeButton = dialog.getButton(Dialog.BUTTON_NEGATIVE);
            negativeButton.setOnClickListener(v -> {
                choose(0, dialogClickCallback::onNegativeClick);
                dialog.dismiss();
            });

            Button neutralButton = dialog.getButton(Dialog.BUTTON_NEUTRAL);
            neutralButton.setOnClickListener(v -> {
                choose(2, dialogClickCallback::onNeutralClick);
                dialog.dismiss();
            });
        }
    }

    private void choose(int newPreference, Runnable onChanged) {
        if (Preferences.getDownloadStoragePreference() == newPreference) return;

        Context context = requireContext().getApplicationContext();
        Preferences.setDownloadStoragePreference(newPreference);
        // No se borra ahora: el gestor de descargas sigue en el almacenamiento viejo hasta reiniciar.
        // Al arrancar, DownloadUtil vacía el viejo y aplica el nuevo; mientras, no se descarga.
        Toast.makeText(context, R.string.download_storage_dialog_sub_summary, Toast.LENGTH_LONG).show();
        onChanged.run();
    }
}
