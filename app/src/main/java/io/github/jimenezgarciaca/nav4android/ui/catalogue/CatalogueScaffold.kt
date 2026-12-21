package io.github.jimenezgarciaca.nav4android.ui.catalogue

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R

/** Una opción del menú de orden: la clave que se guarda y su texto. */
data class SortOption(val key: String, @StringRes val label: Int)

/**
 * Marco común de los catálogos (álbumes, artistas, géneros, listas): barra con atrás, título y
 * filtro por texto; fila de orden; y el contenido debajo.
 */
@Composable
fun CatalogueScaffold(
    title: String,
    filter: String,
    onFilter: (String) -> Unit,
    sort: String,
    sortOptions: List<SortOption>,
    onSort: (String) -> Unit,
    onBack: () -> Unit,
    loading: Boolean,
    empty: Boolean,
    extra: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    var searching by rememberSaveable { mutableStateOf(filter.isNotEmpty()) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { keyboard?.hide(); onBack() }) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.content_description_back))
            }
            if (searching) {
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                TextField(
                    value = filter,
                    onValueChange = onFilter,
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    placeholder = { Text(stringResource(R.string.catalogue_filter_hint)) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                )
                IconButton(onClick = { onFilter(""); searching = false; keyboard?.hide() }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.search_clear))
                }
            } else {
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 8.dp))
                IconButton(onClick = { searching = true }) {
                    Icon(painterResource(R.drawable.ic_search), contentDescription = stringResource(R.string.catalogue_filter_hint))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (sortOptions.isNotEmpty()) SortButton(sort, sortOptions, onSort)
            Box(Modifier.weight(1f))
            extra()
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 4.dp)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (empty && !loading) {
                Text(stringResource(R.string.search_title_empty_response), style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp))
            } else {
                content()
            }
        }
    }
}

@Composable
private fun SortButton(sort: String, options: List<SortOption>, onSort: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.key == sort } ?: options.first()
    Box {
        TextButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_sort_list), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(current.label), modifier = Modifier.padding(start = 8.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(stringResource(option.label)) }, onClick = { open = false; onSort(option.key) })
            }
        }
    }
}
