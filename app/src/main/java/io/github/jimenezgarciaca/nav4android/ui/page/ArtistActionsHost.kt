package io.github.jimenezgarciaca.nav4android.ui.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme

interface ArtistActions {
    fun onFavorite()
    fun onMore()
    fun onRadio()
    fun onShuffle()
    fun onPlay()
}

/**
 * Fila de acciones de la página de artista (R3, esquema A): favorito y ⋮ a la izquierda; Radio,
 * aleatorio y el botón grande, que reproduce las populares, a la derecha.
 */
object ArtistActionsHost {
    @JvmStatic
    fun attach(view: ComposeView, initialFavorite: Boolean, actions: ArtistActions) {
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        view.setContent {
            var favorite by remember { mutableStateOf(initialFavorite) }
            ScreenTheme {
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    IconButton(onClick = {
                        favorite = !favorite
                        actions.onFavorite()
                    }) {
                        Icon(
                            painterResource(if (favorite) R.drawable.ic_favorite else R.drawable.ic_favorites_outlined),
                            contentDescription = stringResource(R.string.content_description_favorite),
                            tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = actions::onMore) {
                        Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_more_options))
                    }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = actions::onRadio, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                        Icon(painterResource(R.drawable.ic_radio), contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.artist_page_radio_button), modifier = Modifier.padding(start = 8.dp))
                    }
                    IconButton(onClick = actions::onShuffle) {
                        Icon(painterResource(R.drawable.ic_shuffle), contentDescription = stringResource(R.string.artist_page_shuffle_button),
                            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    }
                    FilledIconButton(onClick = actions::onPlay, modifier = Modifier.size(56.dp)) {
                        Icon(painterResource(R.drawable.ic_play), contentDescription = stringResource(R.string.artist_page_play_top_songs),
                            modifier = Modifier.size(28.dp))
                    }
                }
            }
        }
    }
}
