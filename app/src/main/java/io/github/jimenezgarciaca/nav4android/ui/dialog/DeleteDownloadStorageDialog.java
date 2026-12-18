package io.github.jimenezgarciaca.nav4android.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.widget.Button;
import android.net.Uri;

import androidx.documentfile.provider.DocumentFile;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.fragment.app.DialogFragment;
import androidx.media3.common.util.UnstableApi;

import io.github.jimenezgarciaca.nav4android.R;
import io.github.jimenezgarciaca.nav4android.databinding.DialogDeleteDownloadStorageBinding;
import io.github.jimenezgarciaca.nav4android.model.Download;
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository;
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil;
import io.github.jimenezgarciaca.nav4android.util.ExternalAudioReader;
import io.github.jimenezgarciaca.nav4android.util.ExternalDownloadMetadataStore;
import io.github.jimenezgarciaca.nav4android.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@OptIn(markerClass = UnstableApi.class)
public class DeleteDownloadStorageDialog extends DialogFragment {

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        DialogDeleteDownloadStorageBinding bind = DialogDeleteDownloadStorageBinding.inflate(getLayoutInflater());

        return new MaterialAlertDialogBuilder(requireContext())
                .setView(bind.getRoot())
                .setTitle(R.string.delete_download_storage_dialog_title)
                .setPositiveButton(R.string.delete_download_storage_dialog_positive_button, null)
                .setNegativeButton(R.string.delete_download_storage_dialog_negative_button, null)
                .create();
    }

    @Override
    public void onResume() {
        super.onResume();
        setButtonAction();
    }

    private void setButtonAction() {
        androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog) getDialog();

        if (dialog != null) {
            Button positiveButton = dialog.getButton(Dialog.BUTTON_POSITIVE);
            positiveButton.setOnClickListener(v -> {
                Context context = requireContext().getApplicationContext();
                new Thread(() -> {
                    // Primero los ficheros de la carpeta propia: se buscan por sus filas, que removeAll borra.
                    String uriString = Preferences.getDownloadDirectoryUri();
                    if (uriString != null) {
                        DocumentFile directory = DocumentFile.fromTreeUri(context, Uri.parse(uriString));
                        if (directory != null && directory.canWrite()) {
                            List<Download> trackedDownloads = new DownloadRepository().getAllDownloads();
                            Map<String, Download> trackedFilesMap = new HashMap<>();
                            for (Download d : trackedDownloads) {
                                if (d.getDownloadUri() != null) {
                                    trackedFilesMap.put(d.getDownloadUri(), d);
                                }
                            }

                            for (DocumentFile file : directory.listFiles()) {
                                String fileUri = file.getUri().toString();
                                if (trackedFilesMap.containsKey(fileUri)) {
                                    file.delete();
                                }
                            }
                        }
                        ExternalDownloadMetadataStore.clear();
                    }

                    // También en modo carpeta: las descargas internas de antes de elegirla seguían ahí.
                    DownloadUtil.getDownloadTracker(context).removeAll();
                    if (uriString != null) ExternalAudioReader.refreshCache();
                }).start();
                dialog.dismiss();
            });

            Button negativeButton = dialog.getButton(Dialog.BUTTON_NEGATIVE);
            negativeButton.setOnClickListener(v -> {
                dialog.dismiss();
            });
        }
    }
}
