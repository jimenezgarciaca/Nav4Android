package io.github.jimenezgarciaca.nav4android.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.bumptech.glide.signature.ObjectKey
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.glide.CustomGlideRequest

/**
 * Carátula de un álbum, una lista o un artista desde el servidor, con el mismo almacenamiento y el
 * mismo modo de ahorro de datos que el resto de la app. Sin carátula, el icono de reserva.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun CoverArt(
    coverArtId: String?,
    modifier: Modifier = Modifier,
    size: Int = 300,
    @DrawableRes placeholderRes: Int = R.drawable.ic_placeholder_album,
    iconSize: Dp = 32.dp,
) {
    val fallback: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(placeholderRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(iconSize),
            )
        }
    }
    val dataSaving = rememberDataSavingMode()
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        if (coverArtId.isNullOrEmpty()) {
            fallback()
        } else {
            GlideImage(
                model = CustomGlideRequest.createUrl(coverArtId, size),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                requestBuilderTransform = { request ->
                    val base = request
                        .signature(ObjectKey(coverArtId))
                        .diskCacheStrategy(CustomGlideRequest.DEFAULT_DISK_CACHE_STRATEGY)
                    if (dataSaving) base.onlyRetrieveFromCache(true) else base
                },
                loading = placeholder(fallback),
                failure = placeholder(fallback),
            )
        }
    }
}

/** Fondo de color con un icono, para lo que no tiene carátula (Favoritos, mezclas). */
@Composable
fun IconTile(@DrawableRes iconRes: Int, background: Color, tint: Color, modifier: Modifier = Modifier, iconSize: Dp = 28.dp) {
    Box(modifier.background(background), contentAlignment = Alignment.Center) {
        Icon(painterResource(iconRes), contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}
