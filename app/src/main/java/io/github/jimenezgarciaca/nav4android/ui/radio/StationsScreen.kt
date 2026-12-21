package io.github.jimenezgarciaca.nav4android.ui.radio

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.signature.ObjectKey
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.subsonic.models.InternetRadioStation
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.util.RadioCoverArtDownloader

interface StationsActions {
    fun play(station: InternetRadioStation)
    fun edit(station: InternetRadioStation)
    fun add()
    fun refresh()
}

/** Emisoras (R3): un toque suena; ⋮ o mantener pulsado edita; tirar hacia abajo actualiza. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationsScreen(stations: List<InternetRadioStation>?, refreshing: Boolean, actions: StationsActions) {
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = actions::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().nestedScroll(rememberNestedScrollInteropConnection()),
            contentPadding = PaddingValues(bottom = dimensionResource(R.dimen.global_padding_bottom)),
        ) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.home_title_internet_radio_station), style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = actions::add) {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.home_subtitle_new_internet_radio_station), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            if (stations != null && stations.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.radio_station_info_empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.radio_station_info_empty_subtitle), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            items(stations.orEmpty(), key = { it.id ?: it.streamUrl.orEmpty() }) { StationRow(it, actions) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StationRow(station: InternetRadioStation, actions: StationsActions) {
    val name = station.name.orEmpty()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .combinedClickable(onClick = { actions.play(station) }, onLongClick = { actions.edit(station) })
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StationCover(station, Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                if (station.id?.startsWith("local_") == true) {
                    Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.padding(start = 8.dp)) {
                        Text(stringResource(R.string.radio_local_badge), style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
            Text(station.streamUrl.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { actions.edit(station) }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.content_description_options_item, name))
        }
    }
}

/** Misma prioridad que antes: carátula guardada en el móvil, la del servidor, la web si es una imagen, el icono. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun StationCover(station: InternetRadioStation, modifier: Modifier) {
    val local = station.id?.let { RadioCoverArtDownloader.getLocalCoverFile(it) }?.takeIf { it.exists() }
    val home = station.homePageUrl?.takeIf { it.isNotEmpty() && MusicUtil.isImageUrl(it) }
    when {
        local != null -> Box(modifier) {
            GlideImage(model = local, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                requestBuilderTransform = { it.signature(ObjectKey(local.lastModified())) })
        }
        !station.coverArt.isNullOrEmpty() -> CoverArt(station.coverArt, modifier, size = 150, placeholderRes = R.drawable.ic_placeholder_radio, iconSize = 22.dp)
        home != null -> Box(modifier) {
            GlideImage(model = home, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        else -> CoverArt(null, modifier, placeholderRes = R.drawable.ic_placeholder_radio, iconSize = 22.dp)
    }
}
