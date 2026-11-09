package com.eddyizm.tempus.service

import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.eddyizm.tempus.repository.AutomotiveRepository
import com.eddyizm.tempus.util.ConstantsAA
import com.eddyizm.tempus.util.Preferences

private const val TAG = "TracksChangedExtension"

/** Completa las mezclas de Android Auto (Quick, My, Discovery) cuando suena su primera canción. */
@UnstableApi
class TracksChangedExtension(
    private val automotiveRepository: AutomotiveRepository
) : MediaServiceExtension {

    override fun handle(
        player: Player,
        item: MediaItem,
        queueTarget: MediaManager.QueueTarget
    ): Boolean {
        val extras = item.requestMetadata.extras ?: item.mediaMetadata.extras
        val parentId = extras?.getString("parent_id")
        if (parentId?.startsWith(ConstantsAA.MADE_FOR_YOU_SOURCE) != true) return false

        // Solo falta el resto de la mezcla si detrás no hay nada del origen; lo añadido a mano
        // que se conserva al empezarla no cuenta.
        if (hasContextAfterCurrent(player)) return false

        Preferences.setLastInstantMix()

        // disconnect handle
        MediaServiceExtensionRegistry.handler = null

        val withoutPrefix = parentId.removePrefix(ConstantsAA.MADE_FOR_YOU_SOURCE)
        val countStr = withoutPrefix.substringAfter("[").substringBefore("]")
        val mixType = withoutPrefix.substringAfter("]")
        val count = countStr.toIntOrNull() ?: ConstantsAA.NUMBER_OF_TRACKS_IN_SMALL_MIX

        Log.d(TAG, "handle: MadeForYou Mix is running for $mixType count=$count")

        automotiveRepository.madeForYouBuilder.buildAndEnqueue(
            mixType,
            item.mediaId,
            (count - 1),
            queueTarget
        )
        return true
    }

    private fun hasContextAfterCurrent(player: Player): Boolean {
        val current = player.currentMediaItemIndex
        return (current + 1 until player.mediaItemCount).any {
            QueueSections.kindOf(player.getMediaItemAt(it)) == QueueSections.Kind.CONTEXT
        }
    }
}
