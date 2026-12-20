package io.github.jimenezgarciaca.nav4android.ui.sheet

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme

/** Una opción de la hoja. Al tocarla se cierra la hoja y después se ejecuta. */
class SheetAction(@DrawableRes val icon: Int, @StringRes val label: Int, val onClick: () -> Unit)

/** Lo que muestra la hoja; los campos se pueden cambiar con la hoja abierta. */
class OptionsSheetState {
    var title by mutableStateOf("")
    var subtitle by mutableStateOf("")
    var coverArtId by mutableStateOf<String?>(null)
    @DrawableRes var placeholder by mutableStateOf(R.drawable.ic_placeholder_album)
    var circleCover by mutableStateOf(false)
    /** null: sin corazón. */
    var favorite by mutableStateOf<Boolean?>(null)
    var onFavorite: (() -> Unit)? = null
    var onFavoriteLong: (() -> Unit)? = null
    /** Accesos en cuadro de arriba (hasta tres). */
    var quick by mutableStateOf<List<SheetAction>>(emptyList())
    var rows by mutableStateOf<List<SheetAction>>(emptyList())
}

/**
 * Hojas de opciones (R3): cabecera con carátula, título y favorito; tres accesos en cuadro y la
 * lista de opciones. Cada hoja concreta rellena el estado en [setup].
 */
@UnstableApi
abstract class OptionsSheetDialog : BottomSheetDialogFragment() {
    protected val state = OptionsSheetState()
    protected val main: MainActivity get() = requireActivity() as MainActivity

    /** false si faltan los argumentos: la hoja se cierra. */
    protected abstract fun setup(args: Bundle): Boolean

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val args = arguments
        if (args == null || !setup(args)) {
            dismissAllowingStateLoss()
            return View(requireContext())
        }
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { ScreenTheme { OptionsSheet(state) { action -> dismiss(); action.onClick() } } }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OptionsSheet(state: OptionsSheetState, run: (SheetAction) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverArt(state.coverArtId, Modifier.size(56.dp).clip(if (state.circleCover) CircleShape else RoundedCornerShape(6.dp)),
                size = 150, placeholderRes = state.placeholder, iconSize = 24.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(state.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (state.subtitle.isNotEmpty()) {
                    Text(state.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            state.favorite?.let { fav ->
                Box(Modifier.size(48.dp).clip(CircleShape).combinedClickable(role = Role.Button,
                    onClick = { state.favorite = !fav; state.onFavorite?.invoke() },
                    onLongClick = state.onFavoriteLong), contentAlignment = Alignment.Center) {
                    Icon(painterResource(if (fav) R.drawable.ic_favorite else R.drawable.ic_favorites_outlined),
                        contentDescription = stringResource(R.string.content_description_favorite),
                        tint = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        if (state.quick.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.quick.forEach { action ->
                    Surface(onClick = { run(action) }, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(vertical = 12.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(painterResource(action.icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(stringResource(action.label), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                                maxLines = 2, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
        state.rows.forEach { action ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { run(action) }.padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(action.icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(action.label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 20.dp))
            }
        }
    }
}
