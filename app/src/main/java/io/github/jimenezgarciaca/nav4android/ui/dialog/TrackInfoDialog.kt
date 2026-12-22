package io.github.jimenezgarciaca.nav4android.ui.dialog

import android.os.Bundle
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.ui.components.CoverArt
import io.github.jimenezgarciaca.nav4android.ui.nav.Overlay
import io.github.jimenezgarciaca.nav4android.util.AssetLinkUtil
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.util.MusicUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences

/**
 * Información de la pista: cabecera con carátula, título y artista, cómo se pide el fichero al
 * servidor y la ficha técnica. Título, álbum, artista, género y año son enlaces: un toque abre la
 * página y mantener pulsado copia el enlace.
 */
@UnstableApi
class TrackInfoDialog : Overlay() {
    private lateinit var md: MediaMetadata

    override fun onCreate(): Boolean {
        val args = arguments ?: return false
        md = MediaMetadata.Builder()
            .setTitle(args.getCharSequence(ARG_TITLE))
            .setArtist(args.getCharSequence(ARG_ARTIST))
            .setExtras(args.getBundle(ARG_EXTRAS))
            .build()
        return true
    }

    private class Field(@StringRes val label: Int, val value: String, val link: AssetLinkUtil.AssetLink? = null)

    @Composable
    override fun Content() {
        val placeholder = stringResource(R.string.label_placeholder)
        val extras = md.extras
        val isRadio = extras?.getString("type") == Constants.MEDIA_TYPE_RADIO
        val songLink = AssetLinkUtil.buildAssetLink(AssetLinkUtil.TYPE_SONG, extras?.getString("id"))
        val albumLink = AssetLinkUtil.buildAssetLink(AssetLinkUtil.TYPE_ALBUM, extras?.getString("albumId"))
        val artistLink = AssetLinkUtil.buildAssetLink(AssetLinkUtil.TYPE_ARTIST, extras?.getString("artistId"))

        val station = extras?.getString("stationName", md.artist?.toString().orEmpty()) ?: md.artist?.toString().orEmpty()
        val radioArtist = extras?.getString("radioArtist", "").orEmpty()
        val radioTitle = extras?.getString("radioTitle", "").orEmpty()
        val headTitle = if (isRadio) when {
            radioArtist.isNotEmpty() && radioTitle.isNotEmpty() -> "$radioArtist - $radioTitle"
            radioTitle.isNotEmpty() -> radioTitle
            radioArtist.isNotEmpty() -> radioArtist
            else -> station
        } else md.title?.toString().orEmpty()
        val headArtist = if (isRadio) station else md.artist?.toString().orEmpty()

        val fields = if (extras == null) emptyList() else buildList {
            fun str(key: String) = extras.getString(key)?.takeIf { it.isNotEmpty() } ?: placeholder
            fun int(key: String, unit: String = "") = extras.getInt(key, 0).takeIf { it != 0 }?.let { "$it$unit" } ?: placeholder
            val genre = extras.getString("genre")
            val year = extras.getInt("year", 0)
            val genreLink = AssetLinkUtil.parseLinkString(extras.getString("assetLinkGenre"))
                ?: genre?.takeIf { it.isNotEmpty() }?.let { AssetLinkUtil.buildAssetLink(AssetLinkUtil.TYPE_GENRE, it) }
            val yearLink = AssetLinkUtil.parseLinkString(extras.getString("assetLinkYear"))
                ?: year.takeIf { it != 0 }?.let { AssetLinkUtil.buildAssetLink(AssetLinkUtil.TYPE_YEAR, it.toString()) }
            if (isRadio) add(Field(R.string.track_info_station, extras.getString("stationName")?.takeIf { it.isNotEmpty() } ?: placeholder))
            add(Field(R.string.track_info_title, radioTitle.takeIf { isRadio && it.isNotEmpty() } ?: str("title"), songLink))
            add(Field(R.string.track_info_album, str("album"), albumLink))
            add(Field(R.string.track_info_artist, radioArtist.takeIf { isRadio && it.isNotEmpty() } ?: str("artist"), artistLink))
            add(Field(R.string.track_info_track_number, int("track")))
            add(Field(R.string.track_info_year, int("year"), yearLink))
            add(Field(R.string.track_info_genre, genre?.takeIf { it.isNotEmpty() } ?: placeholder, genreLink))
            add(Field(R.string.track_info_size, extras.getLong("size", 0).takeIf { it != 0L }?.let(MusicUtil::getReadableByteCount) ?: placeholder))
            add(Field(R.string.track_info_content_type, str("contentType")))
            add(Field(R.string.track_info_suffix, str("suffix")))
            add(Field(R.string.track_info_transcoded_content_type, str("transcodedContentType")))
            add(Field(R.string.track_info_transcoded_suffix, str("transcodedSuffix")))
            add(Field(R.string.track_info_duration, extras.getInt("duration", 0).takeIf { it != 0 }
                ?.let { MusicUtil.getReadableDurationString(it, false) } ?: placeholder))
            add(Field(R.string.track_info_bitrate, int("bitrate", " kbps")))
            add(Field(R.string.track_info_sampling_rate, int("samplingRate", " Hz")))
            add(Field(R.string.track_info_bit_depth, int("bitDepth", " bits")))
            add(Field(R.string.track_info_path, str("path")))
            add(Field(R.string.track_info_disc_number, int("discNumber")))
        }

        AlertDialog(
            onDismissRequest = ::dismiss,
            confirmButton = { TextButton(onClick = ::dismiss) { Text(stringResource(R.string.track_info_dialog_positive_button)) } },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoverArt(extras?.getString("coverArtId"), Modifier.size(64.dp).clip(RoundedCornerShape(6.dp))
                            .linkable(albumLink ?: songLink), size = 150, placeholderRes = R.drawable.ic_placeholder_song, iconSize = 24.dp)
                        Column(Modifier.padding(start = 12.dp)) {
                            LinkText(headTitle, songLink, MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                            LinkText(headArtist, artistLink ?: songLink, MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text(transcodingSummary(extras), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
                    fields.forEach { field ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(stringResource(field.label), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(120.dp))
                            LinkText(field.value, field.link, MaterialTheme.typography.bodyMedium, Modifier.weight(1f))
                        }
                    }
                }
            },
        )
    }

    @Composable
    private fun LinkText(text: String, link: AssetLinkUtil.AssetLink?, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier) {
        Text(text, style = style, modifier = modifier.linkable(link),
            color = if (link != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }

    @OptIn(ExperimentalFoundationApi::class)
    private fun Modifier.linkable(link: AssetLinkUtil.AssetLink?): Modifier = if (link == null) this else combinedClickable(
        onClick = {
            dismiss()
            main.openAssetLink(link, link.type != AssetLinkUtil.TYPE_SONG)
        },
        onLongClick = {
            AssetLinkUtil.copyToClipboard(main, link)
            Toast.makeText(main, getString(R.string.asset_link_copied_toast, link.id), Toast.LENGTH_SHORT).show()
        },
    )

    private fun transcodingSummary(extras: Bundle?): String {
        val format = MusicUtil.getTranscodingFormatPreference()
        val bitrate = MusicUtil.getBitratePreference().toIntOrNull()?.takeIf { it != 0 }?.let { "${it}kbps" }
        return when {
            extras?.getString("uri", "")?.contains(Constants.DOWNLOAD_URI) == true -> getString(R.string.track_info_summary_downloaded_file)
            Preferences.isServerPrioritized() -> getString(R.string.track_info_summary_server_prioritized)
            format == "raw" && bitrate == null -> getString(R.string.track_info_summary_original_file)
            bitrate == null -> getString(R.string.track_info_summary_transcoding_codec, format)
            format == "raw" -> getString(R.string.track_info_summary_transcoding_bitrate, bitrate)
            else -> getString(R.string.track_info_summary_full_transcode, format, bitrate)
        }
    }

    companion object {
        private const val ARG_TITLE = "track_info_title"
        private const val ARG_ARTIST = "track_info_artist"
        private const val ARG_EXTRAS = "track_info_extras"

        @JvmStatic
        fun newInstance(mediaMetadata: MediaMetadata) = TrackInfoDialog().apply {
            arguments = Bundle().apply {
                putCharSequence(ARG_TITLE, mediaMetadata.title)
                putCharSequence(ARG_ARTIST, mediaMetadata.artist)
                mediaMetadata.extras?.let { putBundle(ARG_EXTRAS, Bundle(it)) }
            }
        }
    }
}
