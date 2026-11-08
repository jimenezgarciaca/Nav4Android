package com.eddyizm.tempus.ui.queue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eddyizm.tempus.R
import com.eddyizm.tempus.subsonic.models.Child
import com.eddyizm.tempus.util.Preferences
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState

data class QueueSongItem(
    val stableId: Any,
    val song: Child,
    // Añadido a mano (parte 2 de la cola); si no, es del origen (parte 3).
    val manual: Boolean = false
)

@Composable
fun PlayerQueueList(
    items: List<QueueSongItem>,
    currentIndex: Int,
    isPlaying: Boolean,
    lazyListState: LazyListState,
    reorderableState: ReorderableLazyListState,
    itemContainerColor: Color,
    onTrackClick: (Int, Child) -> Unit,
    onRemoveTrack: (Int, QueueSongItem) -> Unit,
    modifier: Modifier = Modifier,
    downloadedIds: Set<String> = emptySet(),
    externalRefreshTrigger: Any? = null,
    onDragStarted: () -> Unit = {},
    onDragStopped: () -> Unit = {},
    contextTitle: String? = null
) {
    var hasHandledInitialScroll by remember { mutableStateOf(false) }

    // Only scroll to the active track initially upon opening the queue sheet
    LaunchedEffect(currentIndex, items.isNotEmpty()) {
        if (!hasHandledInitialScroll && currentIndex in items.indices) {
            hasHandledInitialScroll = true
            if (lazyListState.firstVisibleItemIndex != currentIndex) {
                lazyListState.scrollToItem(currentIndex)
            }
        }
    }

    val density = LocalDensity.current
    val cornerRadius = remember(density) {
        with(density) {
            if (Preferences.isCornerRoundingEnabled()) {
                Preferences.getRoundedCornerSize().toDp()
            } else {
                1.toDp()
            }
        }
    }
    val showRating = Preferences.showItemRating()

    if (items.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_playlist),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.player_queue_empty),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    } else {
        val bottomInsets = WindowInsets.systemBars
            .only(WindowInsetsSides.Bottom)
            .asPaddingValues()

        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            state = lazyListState,
            contentPadding = PaddingValues(
                top = 4.dp,
                bottom = bottomInsets.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(
                items = items,
                key = { _, item -> item.stableId }
            ) { index, queueItem ->
                ReorderableItem(
                    state = reorderableState,
                    key = queueItem.stableId
                ) { isDragging ->
                    val handleModifier = Modifier.draggableHandle(
                        onDragStarted = { onDragStarted() },
                        onDragStopped = { onDragStopped() }
                    )
                    val isCurrent = index == currentIndex
                    val sectionLabel = sectionLabelFor(items, index, currentIndex, contextTitle)
                    Column {
                    if (sectionLabel != null && !isDragging) {
                        Text(
                            text = sectionLabel,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp)
                        )
                    }
                    PlayerQueueItem(
                        index = index,
                        item = queueItem,
                        isCurrent = isCurrent,
                        isPlaying = if (isCurrent) isPlaying else false,
                        isPrior = currentIndex >= 0 && index < currentIndex,
                        isDragging = isDragging,
                        dragHandleModifier = handleModifier,
                        itemContainerColor = itemContainerColor,
                        cornerRadius = cornerRadius,
                        showRating = showRating,
                        downloadedIds = downloadedIds,
                        externalRefreshTrigger = externalRefreshTrigger,
                        onClick = onTrackClick,
                        onRemove = onRemoveTrack,
                        canDismiss = items.size > 1
                    )
                    }
                }
            }
        }
    }
}

/**
 * Encabezado de parte que va sobre el primer elemento de cada una: "Siguiente en la cola" sobre
 * lo añadido a mano y "Siguiente de: …" sobre el resto del origen.
 */
@Composable
private fun sectionLabelFor(
    items: List<QueueSongItem>,
    index: Int,
    currentIndex: Int,
    contextTitle: String?
): String? {
    if (currentIndex < 0 || index <= currentIndex) return null
    val item = items[index]
    val first = index == currentIndex + 1
    return when {
        item.manual && first -> stringResource(R.string.player_queue_section_manual)
        !item.manual && (first || items[index - 1].manual) ->
            if (contextTitle.isNullOrBlank()) stringResource(R.string.player_queue_section_context_generic)
            else stringResource(R.string.player_queue_section_context, contextTitle)
        else -> null
    }
}
