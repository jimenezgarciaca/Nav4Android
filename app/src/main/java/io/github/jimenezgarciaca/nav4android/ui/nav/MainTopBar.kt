package io.github.jimenezgarciaca.nav4android.ui.nav

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.repository.ServerRepository
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.util.MusicFolderUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.viewmodel.LibraryViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.MainViewModel

/**
 * Barra superior de Inicio, Emisoras, Biblioteca y Descargas (antes ToolbarFragment): nombre de la
 * app, debajo la biblioteca activa (se toca para cambiarla) o el nombre del servidor, y Ajustes.
 *
 * libraryScoped: la pantalla depende de la biblioteca elegida (no Emisoras ni Descargas).
 * showServer: si no hay biblioteca que elegir, se muestra el servidor (no en Descargas, que son locales).
 */
@UnstableApi
@Composable
fun MainTopBar(activity: MainActivity, owner: LifecycleOwner, libraryScoped: Boolean, showServer: Boolean = true) {
    val libraryViewModel = remember { ViewModelProvider(activity)[LibraryViewModel::class.java] }
    val mainViewModel = remember { ViewModelProvider(activity)[MainViewModel::class.java] }
    val folders by remember { libraryViewModel.getMusicFolders(owner) }.observeAsState()
    val activeId by mainViewModel.activeMusicFolderId.observeAsState()
    val servers by remember { ServerRepository().getLiveServer() }.observeAsState()
    val serverName = servers?.firstOrNull { it.serverId == Preferences.getServerId() }?.serverName
    var menu by remember { mutableStateOf(false) }

    val list = folders.orEmpty()
    // Una sola biblioteca no da a elegir; un filtro activo se muestra siempre para poder quitarlo.
    val canChoose = libraryScoped && (list.size > 1 || Preferences.getActiveMusicFolderId() != null)
    val line = when {
        canChoose -> MusicFolderUtil.resolveMusicFolderName(list, Preferences.getActiveMusicFolderId())
            ?: stringResource(R.string.settings_music_library_all)
        showServer -> serverName
        else -> null
    }
    @Suppress("UNUSED_EXPRESSION") activeId

    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Column(if (canChoose) Modifier.clickable { menu = true } else Modifier) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                if (line != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (canChoose) Icon(painterResource(R.drawable.ic_expand_more_small), contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                val active = Preferences.getActiveMusicFolderId()
                DropdownMenuItem(text = { Text(stringResource(R.string.settings_music_library_all)) },
                    leadingIcon = { RadioButton(selected = active == null, onClick = null) },
                    onClick = { menu = false; mainViewModel.setActiveMusicFolderId(Preferences.MUSIC_FOLDER_ALL) })
                list.filter { it.id != null }.forEach { folder ->
                    DropdownMenuItem(text = { Text(folder.name ?: folder.id.orEmpty()) },
                        leadingIcon = { RadioButton(selected = folder.id == active, onClick = null) },
                        onClick = { menu = false; mainViewModel.setActiveMusicFolderId(folder.id) })
                }
            }
        }
        IconButton(onClick = { activity.navController.navigate(R.id.settingsFragment) }) {
            Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.menu_settings_button))
        }
    }
}
