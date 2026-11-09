package com.eddyizm.tempus.ui.fragment;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.offline.DownloadService;
import androidx.media3.exoplayer.scheduler.Requirements;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.TwoStatePreference;

import com.eddyizm.tempus.BuildConfig;
import com.eddyizm.tempus.R;
import com.eddyizm.tempus.interfaces.DialogClickCallback;
import com.eddyizm.tempus.service.DownloaderService;
import com.eddyizm.tempus.ui.activity.MainActivity;
import com.eddyizm.tempus.ui.dialog.DeleteDownloadStorageDialog;
import com.eddyizm.tempus.ui.dialog.DownloadStorageDialog;
import com.eddyizm.tempus.util.ExternalAudioReader;
import com.eddyizm.tempus.util.Preferences;
import com.eddyizm.tempus.util.UIUtil;

import java.util.Locale;
import java.util.Map;

/**
 * Ajustes reducidos a los de Spotify: cuenta, reproducción, calidad, ahorro de datos y descargas,
 * privacidad, idioma y versión. El resto de opciones de Tempus se quitaron y valen su defecto.
 */
@OptIn(markerClass = UnstableApi.class)
public class SettingsContainerFragment extends PreferenceFragmentCompat {

    private MainActivity activity;
    private ActivityResultLauncher<Intent> directoryPickerLauncher;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        directoryPickerLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;
                    Uri uri = result.getData().getData();
                    if (uri == null) return;
                    requireContext().getContentResolver().takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    Preferences.setDownloadDirectoryUri(uri.toString());
                    ExternalAudioReader.refreshCache();
                    Toast.makeText(requireContext(), R.string.settings_download_folder_set, Toast.LENGTH_SHORT).show();
                    updateStorage();
                });
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();
        View view = super.onCreateView(inflater, container, savedInstanceState);
        getListView().setPadding(0, 0, 0, (int) getResources().getDimension(R.dimen.global_padding_bottom));
        return view;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.global_preferences, rootKey);

        initAccount();
        initNormalizeVolume();
        initQuality("max_bitrate_wifi");
        initQuality("max_bitrate_mobile");
        initQuality("max_bitrate_download");
        initDownloadWifiOnly();
        initStorage();
        initLanguage();

        Preference version = findPreference("version");
        if (version != null) version.setSummary(BuildConfig.VERSION_NAME);
    }

    @Override
    public void onStart() {
        super.onStart();
        activity.setBottomNavigationBarVisibility(false);
        activity.setBottomSheetVisibility(false);
    }

    @Override
    public void onResume() {
        super.onResume();
        updateStorage();
    }

    private void initAccount() {
        Preference logout = findPreference("logout");
        if (logout == null) return;

        String user = Preferences.getUser();
        String server = Preferences.getServer();
        if (!TextUtils.isEmpty(user) && !TextUtils.isEmpty(server)) {
            logout.setSummary(user + " · " + Uri.parse(server).getHost());
        }
        logout.setOnPreferenceClickListener(preference -> {
            activity.quit();
            return true;
        });
    }

    /** El interruptor nuevo hereda el modo ReplayGain anterior mientras no se toque. */
    private void initNormalizeVolume() {
        TwoStatePreference normalize = findPreference("normalize_volume");
        if (normalize != null) normalize.setChecked(Preferences.isNormalizeVolume());
    }

    /** Resumen con el nombre de la calidad; un valor antiguo fuera de la lista se muestra en kbps. */
    private void initQuality(String key) {
        ListPreference quality = findPreference(key);
        if (quality == null) return;
        quality.setSummaryProvider(preference -> {
            ListPreference list = (ListPreference) preference;
            CharSequence entry = list.getEntry();
            if (entry != null) return entry;
            String value = list.getValue();
            if (value == null || "0".equals(value)) return getResources().getStringArray(R.array.audio_quality_titles)[0];
            return getString(R.string.settings_quality_custom, value);
        });
    }

    private void initDownloadWifiOnly() {
        Preference wifiOnly = findPreference("download_wifi_only");
        if (wifiOnly == null) return;
        wifiOnly.setOnPreferenceChangeListener((preference, newValue) -> {
            if (newValue instanceof Boolean) {
                boolean enabled = (Boolean) newValue;
                Preferences.setDownloadWifiOnly(enabled);
                Requirements requirements = enabled
                        ? new Requirements(Requirements.NETWORK_UNMETERED)
                        : new Requirements(0);
                DownloadService.sendSetRequirements(requireContext(), DownloaderService.class, requirements, false);
            }
            return true;
        });
    }

    private void initStorage() {
        Preference storage = findPreference("download_storage");
        if (storage != null) {
            storage.setOnPreferenceClickListener(preference -> {
                DownloadStorageDialog dialog = new DownloadStorageDialog(new DialogClickCallback() {
                    @Override
                    public void onPositiveClick() {
                        updateStorage();
                    }

                    @Override
                    public void onNegativeClick() {
                        updateStorage();
                    }

                    @Override
                    public void onNeutralClick() {
                        updateStorage();
                    }
                });
                dialog.show(activity.getSupportFragmentManager(), null);
                return true;
            });
        }

        Preference directory = findPreference("set_download_directory");
        if (directory != null) {
            directory.setOnPreferenceClickListener(preference -> {
                if (Preferences.getDownloadDirectoryUri() != null) {
                    Preferences.setDownloadDirectoryUri(null);
                    Preferences.setDownloadStoragePreference(0);
                    ExternalAudioReader.refreshCache();
                    Toast.makeText(requireContext(), R.string.settings_download_folder_cleared, Toast.LENGTH_SHORT).show();
                    updateStorage();
                } else {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                            | Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    directoryPickerLauncher.launch(intent);
                }
                return true;
            });
        }

        Preference delete = findPreference("delete_download_storage");
        if (delete != null) {
            delete.setOnPreferenceClickListener(preference -> {
                new DeleteDownloadStorageDialog().show(activity.getSupportFragmentManager(), null);
                return true;
            });
        }
    }

    /**
     * "Almacenamiento de descargas" solo tiene sentido con tarjeta SD; la carpeta propia aparece si
     * se eligió esa opción o ya hay una carpeta puesta (entonces sirve para quitarla).
     */
    private void updateStorage() {
        Preference storage = findPreference("download_storage");
        Preference directory = findPreference("set_download_directory");
        String current = Preferences.getDownloadDirectoryUri();

        boolean hasSdCard;
        try {
            java.io.File[] dirs = requireContext().getExternalFilesDirs(null);
            hasSdCard = dirs.length > 1 && dirs[1] != null;
        } catch (Exception e) {
            hasSdCard = false;
        }

        if (storage != null) {
            storage.setVisible(current == null && hasSdCard);
            int pref = Preferences.getDownloadStoragePreference();
            storage.setSummary(pref == 0 ? R.string.download_storage_internal_dialog_negative_button
                    : pref == 1 ? R.string.download_storage_external_dialog_positive_button
                    : R.string.download_storage_directory_dialog_neutral_button);
        }

        if (directory != null) {
            if (current != null) {
                directory.setVisible(true);
                directory.setTitle(R.string.settings_clear_download_folder);
                directory.setSummary(current);
            } else {
                directory.setVisible(Preferences.getDownloadStoragePreference() == 2);
                directory.setTitle(R.string.settings_set_download_folder);
                directory.setSummary(R.string.settings_choose_download_folder);
            }
        }
    }

    private void initLanguage() {
        ListPreference localePref = findPreference("language");
        if (localePref == null) return;

        Map<String, String> locales = UIUtil.getLangPreferenceDropdownEntries(requireContext());
        localePref.setEntries(locales.keySet().toArray(new CharSequence[0]));
        localePref.setEntryValues(locales.values().toArray(new CharSequence[0]));

        String value = localePref.getValue();
        localePref.setSummary(value == null || "default".equals(value)
                ? getString(R.string.settings_system_language)
                : Locale.forLanguageTag(value).getDisplayName());

        localePref.setOnPreferenceChangeListener((preference, newValue) -> {
            if ("default".equals(newValue)) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList());
                preference.setSummary(getString(R.string.settings_system_language));
            } else {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags((String) newValue));
                preference.setSummary(Locale.forLanguageTag((String) newValue).getDisplayName());
            }
            return true;
        });
    }
}
