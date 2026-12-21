package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.os.LocaleListCompat
import androidx.fragment.app.Fragment
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.BuildConfig
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.interfaces.DialogClickCallback
import io.github.jimenezgarciaca.nav4android.service.DownloaderService
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.dialog.DeleteDownloadStorageDialog
import io.github.jimenezgarciaca.nav4android.ui.dialog.DownloadStorageDialog
import io.github.jimenezgarciaca.nav4android.ui.settings.Choice
import io.github.jimenezgarciaca.nav4android.ui.settings.SettingsActions
import io.github.jimenezgarciaca.nav4android.ui.settings.SettingsScreen
import io.github.jimenezgarciaca.nav4android.ui.settings.SettingsState
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.util.UIUtil

/**
 * Ajustes reducidos a los de Spotify (R3, en Compose): cuenta, reproducción, calidad, ahorro de
 * datos y descargas, privacidad, idioma y versión. Guarda en las mismas claves que antes.
 */
@UnstableApi
class SettingsFragment : Fragment(), SettingsActions {
    private val activity get() = requireActivity() as MainActivity
    private val prefs get() = App.getInstance().preferences
    private var landscape = false
    private var state by mutableStateOf<SettingsState?>(null)

    private val folderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri: Uri = result.data?.data ?: return@registerForActivityResult
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        DownloadUtil.useDownloadDirectory(requireContext(), uri)
        Toast.makeText(requireContext(), R.string.settings_download_folder_set, Toast.LENGTH_SHORT).show()
        reload()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { state?.let { ScreenTheme { SettingsScreen(it, this@SettingsFragment) } } }
        }

    override fun onStart() {
        super.onStart()
        activity.setBottomNavigationBarVisibility(false)
        activity.setBottomSheetVisibility(false)
        activity.setNavigationDrawerLock(true)
        activity.setSystemBarsVisibility(!landscape)
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onStop() {
        super.onStop()
        activity.setBottomSheetVisibility(true)
        // El cajón solo se usa en horizontal.
        if (landscape) activity.setNavigationDrawerLock(false)
    }

    private fun reload() {
        val user = Preferences.getUser()
        val server = Preferences.getServer()
        val account = if (!user.isNullOrEmpty() && !server.isNullOrEmpty()) "$user · ${Uri.parse(server).host}" else null
        val titles = resources.getStringArray(R.array.audio_quality_titles)
        val values = resources.getStringArray(R.array.audio_quality_values)
        val folder = Preferences.getDownloadDirectoryUri()
        val storagePref = Preferences.getDownloadStoragePreference()
        val languages = UIUtil.getLangPreferenceDropdownEntries(requireContext()).map { (label, value) -> Choice(value, label) }
        state = SettingsState(
            account = account,
            continuousPlay = Preferences.isContinuousPlayEnabled(),
            normalizeVolume = Preferences.isNormalizeVolume(),
            qualityWifi = prefs.getString(KEY_WIFI, "0").orEmpty(),
            qualityMobile = prefs.getString(KEY_MOBILE, "0").orEmpty(),
            qualityDownload = prefs.getString(KEY_DOWNLOAD, "0").orEmpty(),
            qualities = titles.zip(values) { t, v -> Choice(v, t) },
            dataSaving = Preferences.isDataSavingMode(),
            downloadWifiOnly = Preferences.isDownloadWifiOnly(),
            storageSummary = if (folder != null) null else getString(when (storagePref) {
                0 -> R.string.download_storage_internal_dialog_negative_button
                1 -> R.string.download_storage_external_dialog_positive_button
                else -> R.string.download_storage_directory_dialog_neutral_button
            }),
            folderTitle = when {
                folder != null -> getString(R.string.settings_clear_download_folder)
                storagePref == 2 -> getString(R.string.settings_set_download_folder)
                else -> null
            },
            folderSummary = folder ?: getString(R.string.settings_choose_download_folder),
            scrobbling = Preferences.isScrobblingEnabled(),
            language = prefs.getString(KEY_LANGUAGE, "default") ?: "default",
            languages = languages,
            version = BuildConfig.VERSION_NAME,
        )
    }

    private fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
        reload()
    }

    override fun back() {
        activity.navController.navigateUp()
    }

    override fun logout() = activity.quit()
    override fun setContinuousPlay(on: Boolean) = putBoolean("continuous_play", on)
    override fun setNormalizeVolume(on: Boolean) = putBoolean("normalize_volume", on)
    override fun setScrobbling(on: Boolean) = putBoolean("scrobbling", on)

    override fun setQuality(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
        reload()
    }

    override fun setDataSaving(on: Boolean) {
        Preferences.setDataSavingMode(on)
        reload()
    }

    override fun setDownloadWifiOnly(on: Boolean) {
        Preferences.setDownloadWifiOnly(on)
        // Sin Wi-Fi obligatorio sigue haciendo falta red: con Requirements(0) las descargas
        // arrancaban sin conexión, fallaban y se borraban sus filas.
        val requirements = Requirements(if (on) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)
        DownloadService.sendSetRequirements(requireContext(), DownloaderService::class.java, requirements, false)
        reload()
    }

    override fun storage() {
        DownloadStorageDialog.newInstance(object : DialogClickCallback {
            override fun onPositiveClick() = reload()
            override fun onNegativeClick() = reload()
            override fun onNeutralClick() = reload()
        }).show(activity.supportFragmentManager, null)
    }

    override fun folder() {
        if (Preferences.getDownloadDirectoryUri() != null) {
            DownloadUtil.clearDownloadDirectory()
            Toast.makeText(requireContext(), R.string.settings_download_folder_cleared, Toast.LENGTH_SHORT).show()
            reload()
        } else {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            folderPicker.launch(intent)
        }
    }

    override fun deleteDownloads() {
        DeleteDownloadStorageDialog().show(activity.supportFragmentManager, null)
    }

    override fun setLanguage(value: String) {
        prefs.edit().putString(KEY_LANGUAGE, value).apply()
        if (value == "default") AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        else AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(value))
        reload()
    }

    private companion object {
        const val KEY_WIFI = "max_bitrate_wifi"
        const val KEY_MOBILE = "max_bitrate_mobile"
        const val KEY_DOWNLOAD = "max_bitrate_download"
        const val KEY_LANGUAGE = "language"
    }
}
