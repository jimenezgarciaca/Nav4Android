package io.github.jimenezgarciaca.nav4android.util

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory

@UnstableApi
class DynamicMediaSourceFactory(
    private val context: Context
) : MediaSource.Factory {

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        // Detect radio streams in a backwards-compatible way.
        // Older Tempus versions tagged radio items via MediaMetadata extras
        // (`type == MEDIA_TYPE_RADIO`), while newer upstream changes use an
        // "ir-" mediaId prefix. Support BOTH so radio works after rebases.
        val mediaType = mediaItem.mediaMetadata.extras?.getString("type", "")
        val isRadio = mediaType == Constants.MEDIA_TYPE_RADIO || mediaItem.mediaId.startsWith("ir-")

        val scheme = mediaItem.localConfiguration?.uri?.scheme?.lowercase()
        val isLocalFile = scheme == "content" || scheme == "file"

        val dataSourceFactory: DataSource.Factory = when {
            // For radio streams, use a DataSourceFactory with ICY metadata support
            isRadio -> DownloadUtil.getUpstreamDataSourceFactoryForRadio(context)
            // Los ficheros de la carpeta propia ya están en el móvil: copiarlos a la caché de
            // streaming solo gastaba espacio y echaba de ella lo que sí viene de la red.
            isLocalFile -> DownloadUtil.getUpstreamDataSourceFactory(context)
            else -> DownloadUtil.getCacheDataSourceFactory(context)
        }

        return when {
            mediaItem.localConfiguration?.mimeType == MimeTypes.APPLICATION_M3U8 ||
                    mediaItem.localConfiguration?.uri?.lastPathSegment?.endsWith(".m3u8", ignoreCase = true) == true -> {
                HlsMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
            }

            else -> {
                val extractorsFactory: ExtractorsFactory = DefaultExtractorsFactory()
                val progressiveFactory = ProgressiveMediaSource.Factory(dataSourceFactory, extractorsFactory)

                val uri = mediaItem.localConfiguration?.uri
                val isTranscoding = uri?.getQueryParameter("format") != null && uri.getQueryParameter("format") != "raw"
                
                if (isTranscoding && OpenSubsonicExtensionsUtil.isTranscodeOffsetExtensionAvailable()) {
                     TranscodingMediaSource(mediaItem, dataSourceFactory, progressiveFactory)
                } else {
                     MetadataDurationMediaSource(progressiveFactory.createMediaSource(mediaItem))
                }
            }
        }
    }

    override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory {
        TODO("Not yet implemented")
    }

    override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory {
        TODO("Not yet implemented")
    }

    override fun getSupportedTypes(): IntArray {
        return intArrayOf(
            C.CONTENT_TYPE_HLS,
            C.CONTENT_TYPE_OTHER
        )
    }
}