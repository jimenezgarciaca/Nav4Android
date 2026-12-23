package io.github.jimenezgarciaca.nav4android.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.Html
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import io.github.jimenezgarciaca.nav4android.subsonic.utils.StringUtil
import java.text.DecimalFormat
import java.text.StringCharacterIterator
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object MusicUtil {
    private const val TAG = "MusicUtil"

    private val BITRATE_PATTERN = Regex("""&maxBitRate=\d+""")
    private val FORMAT_PATTERN = Regex("""&format=\w+""")
    private val LINK_PATTERN = Regex("""<a\s+([^>]+)>((?:.(?!</a>))*.)</a>""")

    @JvmStatic
    fun getStreamUri(id: String?, timeOffset: Int): Uri {
        val uri = App.getSubsonicClientInstance(false).buildUrl("stream")

        val transport = getActiveTransport()
        val selectedFormat = transcodingFormatFor(transport)
        val selectedBitrate = bitrateFor(transport, selectedFormat)
        Log.i(TAG, "DEBUG: Requesting Format: $selectedFormat at Bitrate: $selectedBitrate")

        if (!Preferences.isServerPrioritized()) uri.append("&maxBitRate=").append(selectedBitrate)
        if (!Preferences.isServerPrioritized()) uri.append("&format=").append(selectedFormat)
        if (timeOffset > 0) uri.append("&timeOffset=").append(timeOffset)

        uri.append("&id=").append(encodeId(id))

        Log.d(TAG, "getStreamUri: " + StringUtil.redactCredentials(uri))

        return Uri.parse(uri.toString())
    }

    @JvmStatic
    fun getStreamUri(id: String?): Uri = getStreamUri(id, 0)

    // Un id con & # + o espacios rompería la dirección o añadiría parámetros.
    private fun encodeId(id: String?): String = if (id != null) Util.encode(id) else ""

    @JvmStatic
    fun updateStreamUri(uri: Uri?): Uri? {
        if (uri == null) return null

        val scheme = uri.scheme
        // If it is local (content:// or file://), return it IMMEDIATELY.
        // This prevents the code below from appending &maxBitRate to a local path.
        if (scheme == "content" || scheme == "file") return uri

        var s = uri.toString()
        s = s.replace(BITRATE_PATTERN, "")
        s = s.replace(FORMAT_PATTERN, "")

        val transport = getActiveTransport()
        val format = transcodingFormatFor(transport)

        if (!Preferences.isServerPrioritized()) s += "&maxBitRate=" + bitrateFor(transport, format)
        if (!Preferences.isServerPrioritized()) s += "&format=$format"

        return Uri.parse(s)
    }

    @JvmStatic
    fun getDownloadUri(id: String?): Uri {
        val uri = StringBuilder()

        // Del mapa de descargas (una lectura de la tabla por segundo como mucho): al descargar o
        // comprobar un álbum o una lista entera se llamaba aquí por pista, con una lectura de Room
        // en un hilo nuevo esperada desde el hilo principal en cada una.
        val download: Download? = id?.let { MappingUtil.getCachedDownloads()[it] }

        // Solo se reutiliza una dirección http(s) guardada: una content:// (carpeta propia) o una
        // vacía no sirve para volver a descargar con el gestor de descargas.
        val saved = download?.downloadUri
        if (saved == null || !(saved.startsWith("http://") || saved.startsWith("https://"))) {
            uri.append(App.getSubsonicClientInstance(false).buildUrl("download"))
            uri.append("&id=").append(encodeId(id))
        } else {
            // Guardada sin credenciales (o con un token viejo): se le ponen las de ahora.
            uri.append(App.getSubsonicClientInstance(false).withAuth(saved))
        }

        Log.d(TAG, "getDownloadUri: " + StringUtil.redactCredentials(uri))

        return Uri.parse(uri.toString())
    }

    @JvmStatic
    fun getTranscodedDownloadUri(id: String?): Uri {
        val uri = App.getSubsonicClientInstance(false).buildUrl("stream")

        if (!Preferences.isServerPrioritizedInTranscodedDownload()) {
            uri.append("&maxBitRate=").append(getBitratePreferenceForDownload())
        }
        if (!Preferences.isServerPrioritizedInTranscodedDownload()) {
            uri.append("&format=").append(getTranscodingFormatPreferenceForDownload())
        }

        uri.append("&id=").append(encodeId(id))

        Log.d(TAG, "getTranscodedDownloadUri: " + StringUtil.redactCredentials(uri))

        return Uri.parse(uri.toString())
    }

    @JvmStatic
    fun getReadableDurationString(duration: Long?, millis: Boolean): String {
        val length = duration ?: 0L

        var minutes: Long
        val seconds: Long

        if (millis) {
            minutes = (length / 1000) / 60
            seconds = (length / 1000) % 60
        } else {
            minutes = length / 60
            seconds = length % 60
        }

        return if (minutes < 60) {
            String.format(Locale.getDefault(), "%01d:%02d", minutes, seconds)
        } else {
            val hours = minutes / 60
            minutes %= 60
            String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
        }
    }

    @JvmStatic
    fun getReadableDurationString(duration: Int?, millis: Boolean): String =
        getReadableDurationString((duration ?: 0).toLong(), millis)

    @JvmStatic
    fun getReadableAudioQualityString(child: Child): String {
        if (!Preferences.showAudioQuality()) return ""

        val displayChild: Child = MappingUtil.getCachedDownloads()[child.id] ?: child

        // A transcode with no bitrate ceiling has a null bitrate, which used to blank the badge.
        val bitrate = displayChild.bitrate
        val suffix = displayChild.suffix
        val samplingRate = displayChild.samplingRate
        val bitDepth = displayChild.bitDepth
        val hasBitrate = bitrate != null
        val hasSuffix = !suffix.isNullOrEmpty()
        if (!hasBitrate && !hasSuffix) return ""

        var detail = if (bitDepth != null && bitDepth != 0) {
            "$bitDepth/" + (samplingRate?.let { (it / 1000).toString() } ?: "")
        } else if (samplingRate != null) {
            DecimalFormat("0.#").format(samplingRate / 1000.0) + "kHz"
        } else {
            ""
        }

        if (hasSuffix) detail = if (detail.isEmpty()) suffix!! else "$detail $suffix"

        return "• " +
            (if (hasBitrate) "${bitrate}kbps" else "") +
            (if (hasBitrate && detail.isNotEmpty()) " • " else "") +
            detail
    }

    @JvmStatic
    fun getReadableTrackNumber(context: Context, trackNumber: Int?): String =
        trackNumber?.toString() ?: context.getString(R.string.label_placeholder)

    @JvmStatic
    fun getReadableString(string: String?): String =
        if (string != null) Html.fromHtml(string, Html.FROM_HTML_MODE_COMPACT).toString() else ""

    @JvmStatic
    fun forceReadableString(string: String?): String {
        if (string == null) return ""
        return getReadableString(string)
            .replace("&#34;", "\"")
            .replace("&#39;", "'")
            .replace("&amp;", "'")
            .replace(LINK_PATTERN, "")
    }

    @JvmStatic
    fun getReadableByteCount(bytes: Long): String {
        val absB = if (bytes == Long.MIN_VALUE) Long.MAX_VALUE else abs(bytes)

        if (absB < 1024) return "$bytes B"

        var value = absB
        val ci = StringCharacterIterator("KMGTPE")

        var i = 40
        while (i >= 0 && absB > (0xfffccccccccccccL shr i)) {
            value = value shr 10
            ci.next()
            i -= 10
        }

        value *= java.lang.Long.signum(bytes)

        return String.format("%.1f %ciB", value / 1024.0, ci.current())
    }

    @JvmStatic
    fun passwordHexEncoding(plainPassword: String): String =
        "enc:" + plainPassword.map { Integer.toHexString(it.code) }.joinToString("")

    // One second memo of the active network transport so the per song bitrate and format
    // lookups stop firing a getActiveNetwork binder call for every song.
    private const val TRANSPORT_NONE = -1
    private const val TRANSPORT_OTHER = -2
    private const val NETWORK_CACHE_TTL_MS = 1000L

    // Held as one immutable value rather than a transport field and a timestamp field, so a
    // reader cannot pick up a transport paired with someone else's timestamp.
    private class TransportMemo(val transport: Int, val at: Long)

    private val transportMemo = AtomicReference<TransportMemo?>()

    // Ethernet, bluetooth and USB tethering land in TRANSPORT_OTHER and stay there. A VPN lands
    // there only in passing, while the network underneath it hands over.
    @JvmStatic
    fun transportOf(caps: NetworkCapabilities?): Int {
        if (caps == null) return TRANSPORT_NONE
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return NetworkCapabilities.TRANSPORT_WIFI
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return NetworkCapabilities.TRANSPORT_CELLULAR
        return TRANSPORT_OTHER
    }

    // The transport came from the framework with the change, so it replaces whatever is stored:
    // a lookup that began before the callback and finished after it would write back a stale one.
    @JvmStatic
    fun primeActiveTransport(transport: Int) {
        transportMemo.set(TransportMemo(transport, SystemClock.elapsedRealtime()))
    }

    @JvmStatic
    fun getActiveTransport(): Int {
        val now = SystemClock.elapsedRealtime()
        val memo = transportMemo.get()
        if (memo != null && now - memo.at < NETWORK_CACHE_TTL_MS) return memo.transport

        val connectivityManager = connectivityManager()
        val network = connectivityManager.activeNetwork
        val transport = transportOf(network?.let { connectivityManager.getNetworkCapabilities(it) })

        // A value stored while the lookup was running came either from a network callback or from
        // a lookup of its own. Keep it and answer with it rather than overwriting it.
        if (!transportMemo.compareAndSet(memo, TransportMemo(transport, now))) {
            return transportMemo.get()?.transport ?: transport
        }
        return transport
    }

    // The format and the ceiling have to describe the same network, so both resolve from a single
    // transport read. Two reads let a handover land between them and pair settings never configured.
    private fun transcodingFormatFor(transport: Int): String = when (transport) {
        TRANSPORT_NONE -> "raw"
        NetworkCapabilities.TRANSPORT_CELLULAR -> Preferences.getAudioTranscodeFormatMobile()
        else -> Preferences.getAudioTranscodeFormatWifi()
    }

    private fun bitrateFor(transport: Int, format: String): String {
        // No ceiling applies to an untranscoded stream. This also covers TRANSPORT_NONE, which
        // transcodingFormatFor already answers with "raw".
        if (format == "raw") return "0"
        if (transport == NetworkCapabilities.TRANSPORT_CELLULAR) return Preferences.getMaxBitrateMobile()
        return Preferences.getMaxBitrateWifi()
    }

    @JvmStatic
    fun getBitratePreference(): String {
        val transport = getActiveTransport()
        return bitrateFor(transport, transcodingFormatFor(transport))
    }

    @JvmStatic
    fun getTranscodingFormatPreference(): String = transcodingFormatFor(getActiveTransport())

    @JvmStatic
    fun getBitratePreferenceForDownload(): String {
        if (getTranscodingFormatPreferenceForDownload() == "raw") return "0"
        return Preferences.getBitrateTranscodedDownload()
    }

    @JvmStatic
    fun getTranscodingFormatPreferenceForDownload(): String = Preferences.getAudioTranscodeFormatTranscodedDownload()

    // A client transcode leaves the row's inherited Child metadata describing the source rather
    // than the file on disk. Call on any Download row before it is inserted. See issue 502.
    @JvmStatic
    fun applyTranscodedDownloadMetadata(download: Download?) {
        if (download == null) return
        if (!Preferences.preferTranscodedDownload() || Preferences.isServerPrioritizedInTranscodedDownload()) return
        applyTranscodeMetadata(download, getTranscodingFormatPreferenceForDownload(), getBitratePreferenceForDownload())
    }

    // The same rewrite, for a caller that knows the format and ceiling a file was actually fetched
    // with rather than the ones configured now.
    @JvmStatic
    fun applyTranscodeMetadata(download: Download?, format: String?, maxBitRate: String?) {
        if (download == null) return
        if (format == null || format == "raw") return

        download.suffix = format
        // Moves with the suffix, since the track info dialog reads it.
        audioMimeTypeForFormat(format)?.let { download.contentType = it }
        download.samplingRate = null
        download.bitDepth = null

        // maxBitRate is the configured ceiling; "0" means no limit, so the real bitrate is unknown.
        val parsed = maxBitRate?.toIntOrNull()
        download.bitrate = if (parsed != null && parsed > 0) parsed else null
    }

    // Inverse of audioFormatLabel. Null for an unrecognized format, so callers keep what they have.
    @JvmStatic
    fun audioMimeTypeForFormat(format: String?): String? = when (format?.lowercase()) {
        "opus" -> "audio/opus"
        "aac" -> "audio/aac"
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        else -> null
    }

    // The file's format on the server, from its path, since a transcoded download's suffix is rewritten.
    @JvmStatic
    fun sourceSuffix(extras: Bundle?): String? {
        if (extras == null) return null
        val path = extras.getString("path")
        if (path != null) {
            val dot = path.lastIndexOf('.')
            val slash = max(path.lastIndexOf('/'), path.lastIndexOf('\\'))
            if (dot > slash && dot < path.length - 1) return path.substring(dot + 1)
        }
        return extras.getString("suffix")
    }

    // Maps a Media3 sample MIME type (e.g. "audio/flac") to a short, user-facing format
    // label (e.g. "flac"). Returns null when the mime is null. Used to show the format the
    // player is actually decoding rather than the requested transcode preference. See #579.
    @JvmStatic
    fun audioFormatLabel(sampleMimeType: String?): String? {
        if (sampleMimeType == null) return null
        val mime = sampleMimeType.lowercase()
        return when {
            mime.contains("flac") -> "flac"
            mime.contains("opus") -> "opus"
            mime.contains("vorbis") -> "vorbis"
            mime.contains("mp4a") || mime.contains("aac") -> "aac"
            mime.contains("mpeg") || mime.contains("mp3") -> "mp3"
            mime.contains("alac") -> "alac"
            mime.contains("eac3") -> "eac3"
            mime.contains("ac3") -> "ac3"
            mime.contains("pcm") || mime.contains("raw") || mime.contains("wav") -> "wav"
            mime.contains("ogg") -> "ogg"
            else -> {
                val slash = mime.indexOf('/')
                if (slash >= 0 && slash < mime.length - 1) mime.substring(slash + 1) else mime
            }
        }
    }

    // The player reports the decoded codec (aac, vorbis, opus), but the source "suffix" is often a
    // container name (m4a, ogg, oga) that legitimately holds that codec. Treating a container/codec
    // pair as a mismatch would tag direct-played files as "(transcoding)". Only report a transcode
    // when the decoded codec is not one the source container can carry. See issue 579 and 669.
    @JvmStatic
    fun isTranscodedFormat(decodedLabel: String?, sourceSuffix: String?): Boolean {
        if (decodedLabel.isNullOrEmpty()) return false
        if (sourceSuffix.isNullOrEmpty()) return false
        if (decodedLabel.equals(sourceSuffix, ignoreCase = true)) return false
        return when (sourceSuffix.lowercase()) {
            "m4a", "m4b", "mp4" -> decodedLabel != "aac" && decodedLabel != "alac"
            "ogg", "oga" -> decodedLabel != "vorbis" && decodedLabel != "opus" && decodedLabel != "flac"
            else -> true
        }
    }

    // True when the current item is played from the device (a content or file uri scheme)
    // rather than streamed and transcoded by the server. Returns false when the browser is
    // null or the current item has no resolvable uri. See issue 579.
    @UnstableApi
    @JvmStatic
    fun isCurrentTrackLocal(browser: MediaBrowser?): Boolean {
        val currentUri = browser?.currentMediaItem?.requestMetadata?.mediaUri ?: return false
        val scheme = currentUri.scheme
        return scheme == "content" || scheme == "file"
    }

    // The audio Format the player is currently decoding, so callers can show what is really
    // playing instead of the requested transcode preference. Prefers the selected audio track;
    // on the first load the controller can report tracks before one is marked selected, so it
    // falls back to the first audio track and returns null only when no audio track is
    // available yet. See issue 579.
    @UnstableApi
    @JvmStatic
    fun getCurrentAudioFormat(browser: MediaBrowser?): Format? {
        if (browser == null) return null
        var firstAudio: Format? = null
        for (group in browser.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) return group.getTrackFormat(i)
                if (firstAudio == null) firstAudio = group.getTrackFormat(i)
            }
        }
        return firstAudio
    }

    // The original source suffix (for example "flac" or "m4a") stored on the current item's
    // metadata, used to decide whether the decoded format differs from the source. Returns
    // null when the browser is null or no suffix is present. See issue 579.
    @UnstableApi
    @JvmStatic
    fun getCurrentOriginalSuffix(browser: MediaBrowser?): String? =
        browser?.mediaMetadata?.extras?.getString("suffix", null)

    @JvmStatic
    fun limitPlayableMedia(toLimit: List<Child>, position: Int): List<Child> {
        if (toLimit.isNotEmpty() && toLimit.size > Constants.PLAYABLE_MEDIA_LIMIT) {
            val from = if (position < Constants.PRE_PLAYABLE_MEDIA) 0 else position - Constants.PRE_PLAYABLE_MEDIA
            val to = min(from + Constants.PLAYABLE_MEDIA_LIMIT, toLimit.size)
            return toLimit.subList(from, to)
        }
        return toLimit
    }

    @JvmStatic
    fun getPlayableMediaPosition(toLimit: List<Child>, position: Int): Int {
        if (toLimit.isNotEmpty() && toLimit.size > Constants.PLAYABLE_MEDIA_LIMIT) {
            return min(position, Constants.PRE_PLAYABLE_MEDIA)
        }
        return position
    }

    private fun connectivityManager(): ConnectivityManager =
        App.getContext().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    @JvmStatic
    fun ratingFilter(toFilter: MutableList<Child>?) {
        if (toFilter.isNullOrEmpty()) return
        val minRating = Preferences.getMinStarRatingAccepted()
        val filtered = toFilter.filter { it.userRating == null || it.userRating!! >= minRating }
        toFilter.clear()
        toFilter.addAll(filtered)
    }

    @JvmStatic
    fun isImageUrl(url: String?): Boolean {
        if (url.isNullOrEmpty()) return false
        // Se corta en ? y en #: con solo ?, "http://192.168.1.1/config#.jpg" pasaba por imagen.
        var path = url.lowercase(Locale.ROOT).trim()
        var cut = path.length
        val query = path.indexOf('?')
        val fragment = path.indexOf('#')
        if (query >= 0) cut = min(cut, query)
        if (fragment >= 0) cut = min(cut, fragment)
        path = path.substring(0, cut)

        return path.endsWith(".jpg") || path.endsWith(".jpeg") ||
            path.endsWith(".png") || path.endsWith(".webp") ||
            path.endsWith(".gif") || path.endsWith(".bmp") ||
            path.endsWith(".svg")
    }
}
