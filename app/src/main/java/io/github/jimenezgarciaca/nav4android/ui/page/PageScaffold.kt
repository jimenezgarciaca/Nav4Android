package io.github.jimenezgarciaca.nav4android.ui.page

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R

/** Una opción del menú ⋮ de una página; con [checked] se muestra como casilla. */
class PageMenuItem(@StringRes val label: Int, val checked: Boolean? = null, val onClick: () -> Unit)

/**
 * Marco de las páginas de álbum, artista y lista (R3): barra con atrás, título (aparece al pasar la
 * cabecera) y menú ⋮; debajo, una sola lista con la cabecera y las canciones.
 */
@Composable
fun PageScaffold(title: String, onBack: () -> Unit, menu: List<PageMenuItem>, content: LazyListScope.() -> Unit) {
    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.content_description_back))
            }
            Text(if (scrolled) title else "", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 8.dp))
            if (menu.isNotEmpty()) {
                Box {
                    IconButton(onClick = { open = true }) {
                        Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_more_options))
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        menu.forEach { item ->
                            DropdownMenuItem(
                                text = { Text(stringResource(item.label)) },
                                trailingIcon = item.checked?.let { c -> { Checkbox(checked = c, onCheckedChange = null) } },
                                onClick = { open = false; item.onClick() },
                            )
                        }
                    }
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState,
            contentPadding = PaddingValues(bottom = dimensionResource(R.dimen.global_padding_bottom)), content = content)
    }
}

/** Separador de disco en un álbum de varios discos. */
@Composable
fun DiscHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
}
