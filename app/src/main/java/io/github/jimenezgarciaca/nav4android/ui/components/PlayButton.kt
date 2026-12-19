package io.github.jimenezgarciaca.nav4android.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R

/**
 * Botón redondo de reproducir de las casillas y carátulas. El área táctil es como mínimo de 48 dp
 * aunque el círculo dibujado sea más pequeño.
 */
@Composable
fun PlayButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, diameter: Dp = 40.dp) {
    FilledIconButton(onClick = onClick, modifier = modifier.size(diameter)) {
        Icon(
            painter = painterResource(R.drawable.ic_play),
            contentDescription = stringResource(R.string.content_description_play_item, label),
            modifier = Modifier.size(diameter * 0.5f),
        )
    }
}
