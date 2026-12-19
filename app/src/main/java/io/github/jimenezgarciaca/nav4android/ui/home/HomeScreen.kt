package io.github.jimenezgarciaca.nav4android.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.ui.components.IconTile
import io.github.jimenezgarciaca.nav4android.ui.components.PlayButton
import io.github.jimenezgarciaca.nav4android.util.Constants

/** Una mezcla de «Tus mezclas»: favoritos, descubrimiento o la radio de un artista. */
data class HomeMix(
    val kind: Kind,
    val title: String,
    val subtitle: String,
    val coverArtId: String? = null,
    val artistId: String? = null,
    val artistName: String? = null,
) {
    enum class Kind { FAVORITES, DISCOVERY, ARTIST }
}

/** Lo que la pantalla pide al fragmento. Todo suena o navega desde allí. */
interface HomeActions {
    fun openFavorites()
    fun playFavorites()
    fun openAlbum(album: AlbumID3)
    fun playAlbum(album: AlbumID3)
    fun albumOptions(album: AlbumID3)
    fun playMix(mix: HomeMix)
    fun seeAll(key: String)
}

data class HomeState(
    val recent: List<AlbumID3>?,
    val mixes: List<HomeMix>,
    val newest: List<AlbumID3>?,
    val frequent: List<AlbumID3>?,
    val refreshing: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(state: HomeState, actions: HomeActions, onRefresh: () -> Unit, quickAccessSlots: Int) {
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(rememberNestedScrollInteropConnection()),
            contentPadding = PaddingValues(bottom = dimensionResource(R.dimen.global_padding_bottom)),
        ) {
            item { QuickAccess(state.recent, actions, quickAccessSlots) }
            item { SectionHeader(stringResource(R.string.home_section_mixes)) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.mixes) { mix -> MixCard(mix) { actions.playMix(mix) } }
                }
            }
            albumSection(R.string.home_title_recently_added, Constants.ALBUM_RECENTLY_ADDED, state.newest, actions)
            albumSection(R.string.home_title_most_played, Constants.ALBUM_MOST_PLAYED, state.frequent, actions)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.albumSection(
    titleRes: Int,
    seeAllKey: String,
    albums: List<AlbumID3>?,
    actions: HomeActions,
) {
    if (albums.isNullOrEmpty()) return
    item(key = seeAllKey) {
        SectionHeader(stringResource(titleRes), onSeeAll = { actions.seeAll(seeAllKey) })
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(albums) { album -> AlbumCard(album, actions) }
        }
    }
}

@Composable
private fun SectionHeader(title: String, onSeeAll: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 20.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (onSeeAll != null) {
            TextButton(onClick = onSeeAll) { Text(stringResource(R.string.home_see_all)) }
        }
    }
}

/** Favoritos y lo escuchado hace poco en dos columnas; mientras carga, el hueco ya ocupa su sitio. */
@Composable
private fun QuickAccess(recent: List<AlbumID3>?, actions: HomeActions, slots: Int) {
    val favoritesLabel = stringResource(R.string.library_title_favorites)
    val tiles: List<@Composable (Modifier) -> Unit> = buildList {
        add { m ->
            QuickTile(
                title = favoritesLabel,
                art = {
                    IconTile(R.drawable.ic_favorite, MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.onPrimaryContainer, it)
                },
                onOpen = actions::openFavorites,
                onPlay = actions::playFavorites,
                onLongPress = null,
                modifier = m,
            )
        }
        recent.orEmpty().take(slots - 1).forEach { album ->
            add { m ->
                QuickTile(
                    title = album.name.orEmpty(),
                    art = { CoverArt(album.coverArtId, it, size = 120, iconSize = 20.dp) },
                    onOpen = { actions.openAlbum(album) },
                    onPlay = { actions.playAlbum(album) },
                    onLongPress = { actions.albumOptions(album) },
                    modifier = m,
                )
            }
        }
    }
    val rows = (slots + 1) / 2
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (r in 0 until rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in 0..1) {
                    val tile = tiles.getOrNull(r * 2 + c)
                    if (tile != null) tile(Modifier.weight(1f)) else Spacer(Modifier.weight(1f).height(QUICK_TILE_HEIGHT))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickTile(
    title: String,
    art: @Composable (Modifier) -> Unit,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onLongPress: (() -> Unit)?,
    modifier: Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier.height(QUICK_TILE_HEIGHT),
    ) {
        Row(
            modifier = Modifier.combinedClickable(onClick = onOpen, onLongClick = onLongPress),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            art(Modifier.size(QUICK_TILE_HEIGHT))
            Text(
                title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            PlayButton(title, onPlay, Modifier.padding(end = 8.dp), diameter = 32.dp)
        }
    }
}

@Composable
private fun MixCard(mix: HomeMix, onClick: () -> Unit) {
    Column(Modifier.width(CARD_WIDTH).clip(RoundedCornerShape(8.dp)).combinedClickableCompat(onClick)) {
        val artModifier = Modifier.size(CARD_WIDTH).clip(RoundedCornerShape(8.dp))
        when (mix.kind) {
            HomeMix.Kind.FAVORITES -> IconTile(R.drawable.ic_favorite, MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer, artModifier, 48.dp)
            HomeMix.Kind.DISCOVERY -> IconTile(R.drawable.ic_shuffle, MaterialTheme.colorScheme.tertiaryContainer,
                MaterialTheme.colorScheme.onTertiaryContainer, artModifier, 48.dp)
            HomeMix.Kind.ARTIST -> CoverArt(mix.coverArtId, artModifier)
        }
        CardTexts(mix.title, mix.subtitle, subtitleLines = 2)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCard(album: AlbumID3, actions: HomeActions) {
    Column(
        Modifier.width(CARD_WIDTH).clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = { actions.openAlbum(album) }, onLongClick = { actions.albumOptions(album) }),
    ) {
        Box(Modifier.size(CARD_WIDTH)) {
            CoverArt(album.coverArtId, Modifier.fillMaxSize().aspectRatio(1f).clip(RoundedCornerShape(8.dp)))
            PlayButton(album.name.orEmpty(), { actions.playAlbum(album) }, Modifier.align(Alignment.BottomEnd).padding(8.dp))
        }
        CardTexts(album.name.orEmpty(), album.artist.orEmpty(), subtitleLines = 1)
    }
}

@Composable
private fun CardTexts(title: String, subtitle: String, subtitleLines: Int) {
    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 8.dp))
    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = subtitleLines, overflow = TextOverflow.Ellipsis)
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit): Modifier = this.then(Modifier.combinedClickable(onClick = onClick))

private val CARD_WIDTH = 140.dp
private val QUICK_TILE_HEIGHT = 56.dp
