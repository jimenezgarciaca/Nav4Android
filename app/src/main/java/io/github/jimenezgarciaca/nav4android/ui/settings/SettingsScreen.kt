package io.github.jimenezgarciaca.nav4android.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R

/** Una lista de opciones con su valor guardado y su texto. */
data class Choice(val value: String, val label: String)

/** Todo lo que muestra Ajustes. Lo rellena SettingsFragment desde las preferencias. */
data class SettingsState(
    val account: String?,
    val continuousPlay: Boolean,
    val normalizeVolume: Boolean,
    val qualityWifi: String,
    val qualityMobile: String,
    val qualityDownload: String,
    val qualities: List<Choice>,
    val dataSaving: Boolean,
    val downloadWifiOnly: Boolean,
    /** null: no se muestra (hay carpeta propia). */
    val storageSummary: String?,
    /** null: no se muestra. */
    val folderTitle: String?,
    val folderSummary: String?,
    val scrobbling: Boolean,
    val language: String,
    val languages: List<Choice>,
    val version: String,
)

interface SettingsActions {
    fun back()
    fun logout()
    fun setContinuousPlay(on: Boolean)
    fun setNormalizeVolume(on: Boolean)
    fun setQuality(key: String, value: String)
    fun setDataSaving(on: Boolean)
    fun setDownloadWifiOnly(on: Boolean)
    fun storage()
    fun folder()
    fun deleteDownloads()
    fun setScrobbling(on: Boolean)
    fun setLanguage(value: String)
}

/** Ajustes (R3) en Compose: las mismas opciones que antes, en el mismo orden. */
@Composable
fun SettingsScreen(state: SettingsState, actions: SettingsActions) {
    var picking by remember { mutableStateOf<Triple<String, String, List<Choice>>?>(null) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions::back) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.content_description_back))
            }
            Text(stringResource(R.string.menu_settings_button), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 8.dp))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = dimensionResource(R.dimen.global_padding_bottom))) {
            item { Section(R.string.settings_section_account) }
            item { Entry(stringResource(R.string.settings_logout_title), state.account, onClick = actions::logout) }

            item { Section(R.string.settings_section_playback) }
            item { Toggle(R.string.settings_autoplay_title, R.string.settings_autoplay_summary, state.continuousPlay, actions::setContinuousPlay) }
            item { Toggle(R.string.settings_normalize_volume_title, R.string.settings_normalize_volume_summary, state.normalizeVolume, actions::setNormalizeVolume) }

            item { Section(R.string.settings_section_quality) }
            listOf(
                Triple(KEY_WIFI, R.string.settings_quality_wifi, state.qualityWifi),
                Triple(KEY_MOBILE, R.string.settings_quality_mobile, state.qualityMobile),
                Triple(KEY_DOWNLOAD, R.string.settings_quality_download, state.qualityDownload),
            ).forEach { (key, title, value) ->
                item(key) {
                    val label = qualityLabel(value, state.qualities)
                    val titleText = stringResource(title)
                    Entry(titleText, label) { picking = Triple(key, titleText, state.qualities) }
                }
            }

            item { Section(R.string.settings_section_offline) }
            item { Toggle(R.string.settings_data_saver_title, R.string.settings_data_saver_summary, state.dataSaving, actions::setDataSaving) }
            item { Toggle(R.string.settings_download_wifi_only_title, R.string.settings_download_wifi_only_summary, state.downloadWifiOnly, actions::setDownloadWifiOnly) }
            state.storageSummary?.let { summary -> item { Entry(stringResource(R.string.settings_download_storage_title), summary, onClick = actions::storage) } }
            state.folderTitle?.let { title -> item { Entry(title, state.folderSummary, onClick = actions::folder) } }
            item { Entry(stringResource(R.string.settings_delete_download_storage_title), stringResource(R.string.settings_delete_download_storage_summary), onClick = actions::deleteDownloads) }

            item { Section(R.string.settings_section_privacy) }
            item { Toggle(R.string.settings_scrobble_title_simple, R.string.settings_scrobble_summary_simple, state.scrobbling, actions::setScrobbling) }

            item { Section(R.string.settings_section_language) }
            item {
                val title = stringResource(R.string.settings_language)
                Entry(title, state.languages.firstOrNull { it.value == state.language }?.label ?: stringResource(R.string.settings_system_language)) {
                    picking = Triple(KEY_LANGUAGE, title, state.languages)
                }
            }

            item { Section(R.string.settings_about_title) }
            item { Entry(stringResource(R.string.settings_version_title), state.version) }
        }
    }

    picking?.let { (key, title, choices) ->
        val current = when (key) {
            KEY_WIFI -> state.qualityWifi
            KEY_MOBILE -> state.qualityMobile
            KEY_DOWNLOAD -> state.qualityDownload
            else -> state.language
        }
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text(title) },
            text = {
                Column {
                    choices.forEach { choice ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected = choice.value == current, role = Role.RadioButton) {
                                picking = null
                                if (key == KEY_LANGUAGE) actions.setLanguage(choice.value) else actions.setQuality(key, choice.value)
                            }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = choice.value == current, onClick = null)
                            Text(choice.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = null }) { Text(stringResource(R.string.playlist_editor_dialog_negative_button)) } },
        )
    }
}

const val KEY_WIFI = "max_bitrate_wifi"
const val KEY_MOBILE = "max_bitrate_mobile"
const val KEY_DOWNLOAD = "max_bitrate_download"
private const val KEY_LANGUAGE = "language"

/** Un valor antiguo fuera de la lista se muestra en kbps; vacío o 0 es la calidad original. */
@Composable
private fun qualityLabel(value: String, qualities: List<Choice>): String =
    qualities.firstOrNull { it.value == value }?.label
        ?: if (value.isEmpty() || value == "0") qualities.firstOrNull()?.label.orEmpty()
        else stringResource(R.string.settings_quality_custom, value)

@Composable
private fun Section(title: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp))
}

@Composable
private fun Entry(title: String, summary: String?, onClick: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (!summary.isNullOrEmpty()) {
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Toggle(title: Int, summary: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .selectable(selected = checked, role = Role.Switch) { onChange(!checked) }
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(summary), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
