package io.github.jimenezgarciaca.nav4android.util

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import androidx.media3.common.Player
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.subsonic.models.OpenSubsonicExtension
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

object Preferences {
    const val THEME = "theme"
    private const val SERVER = "server"
    private const val USER = "user"
    private const val PASSWORD = "password"
    private const val TOKEN = "token"
    private const val SALT = "salt"
    private const val LOW_SECURITY = "low_security"
    private const val CLIENT_CERT = "client_cert"
    private const val CUSTOM_HEADERS = "custom_headers"
    private const val BATTERY_OPTIMIZATION = "battery_optimization"
    private const val NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"
    private const val QUEUE_CONTEXT_TITLE = "queue_context_title"
    private const val SIMILAR_RADIO_SEED = "similar_radio_seed"
    private const val LAST_SECTION = "last_section"
    private const val SERVER_ID = "server_id"
    private const val OPEN_SUBSONIC = "open_subsonic"
    private const val OPEN_SUBSONIC_EXTENSIONS = "open_subsonic_extensions"
    private const val PLAYBACK_SPEED = "playback_speed"
    private const val PLAYBACK_SPEED_PITCH = "playback_speed_pitch"
    private const val PLAYBACK_SPEED_MANUAL_PITCH = "playback_speed_manual_pitch"
    private const val PLAYBACK_SPEED_MANUAL_PITCH_VALUE = "playback_speed_manual_pitch_value"
    private const val BITRATE_VISIBLE = "bitrate_visible"
    private const val QUICK_ACTION_VISIBLE = "quick_action_visible"
    private const val SKIP_SILENCE = "skip_silence"
    private const val SHUFFLE_MODE = "shuffle_mode"
    private const val REPEAT_MODE = "repeat_mode"
    private const val MAX_BITRATE_WIFI = "max_bitrate_wifi"
    private const val MAX_BITRATE_MOBILE = "max_bitrate_mobile"
    private const val AUDIO_TRANSCODE_FORMAT_WIFI = "audio_transcode_format_wifi"
    private const val AUDIO_TRANSCODE_FORMAT_MOBILE = "audio_transcode_format_mobile"
    private const val DOWNLOAD_WIFI_ONLY = "download_wifi_only"
    private const val DOWNLOAD_DATABASE_REPAIRED = "download_database_repaired_version"
    private const val DOWNLOAD_REPAIR_ATTEMPTS = "download_repair_attempts"
    private const val ALBUM_ARTIST_BACKFILLED = "album_artist_backfilled_version"
    private const val ALBUM_ARTIST_ATTEMPTS = "album_artist_backfill_attempts"
    private const val ALBUM_ARTIST_ATTEMPTS_VERSION = "album_artist_backfill_attempts_version"
    private const val DATA_SAVING_MODE = "data_saving_mode"
    private const val SERVER_UNREACHABLE = "server_unreachable"
    private const val SYNC_STARRED_ALBUMS_FOR_OFFLINE_USE = "sync_starred_albums_for_offline_use"
    private const val SYNC_STARRED_TRACKS_FOR_OFFLINE_USE = "sync_starred_tracks_for_offline_use"
    private const val REPLAY_GAIN_MODE = "replay_gain_mode"
    private const val STREAMING_CACHE_STORAGE = "streaming_cache_storage"
    private const val DOWNLOAD_STORAGE = "download_storage"
    private const val DOWNLOAD_DIRECTORY_URI = "download_directory_uri"
    private const val DEFAULT_DOWNLOAD_VIEW_TYPE = "default_download_view_type"
    private const val AUDIO_TRANSCODE_DOWNLOAD = "audio_transcode_download"
    private const val MAX_BITRATE_DOWNLOAD = "max_bitrate_download"
    private const val AUDIO_TRANSCODE_FORMAT_DOWNLOAD = "audio_transcode_format_download"
    private const val SCROBBLING = "scrobbling"
    private const val CONTINUOUS_PLAY = "continuous_play"
    private const val LAST_INSTANT_MIX = "last_instant_mix"
    private const val HOME_SORT_PLAYLISTS = "home_sort_playlists"
    private const val DEFAULT_HOME_SORT_PLAYLISTS_SORT_ORDER = Constants.PLAYLIST_ORDER_BY_NAME
    private const val ALBUM_SORT_ORDER = "album_sort_order"
    private const val DEFAULT_ALBUM_SORT_ORDER = Constants.ALBUM_ORDER_BY_NAME
    private const val ARTIST_DISPLAY_BIOGRAPHY= "artist_display_biography"
    
    private const val ACTIVE_MUSIC_FOLDER_ID = "active_music_folder_id"

    const val MUSIC_FOLDER_ALL = "default"

    /*
     * Durable per-song resume points, kept outside the queue table because the queue is
     * rebuilt/emptied on every track switch (single-item timeline), which would otherwise wipe
     * saved positions. Each entry also carries enough metadata to render a "Continue listening"
     * overview without server lookups.
     */
    private const val RESUME_POINTS = "resume_points"

    // Hard cap on stored resume points. Ours is a single prefs string that every read re-parses
    // and every write re-serializes, so without a cap it grew to thousands of entries / multiple
    // MB of JSON churn per operation (see capResumePoints).
    private const val MAX_RESUME_POINTS = 200

    data class ResumePoint(
        val id: String,
        val position: Long,
        val title: String?,
        val album: String?,
        val artist: String?,
        val albumId: String?,
        val coverArtId: String?,
        // Media type (podcast/audiobook/...) so a card-resumed item is re-queued with the
        // same resumability it had when the point was saved (see isResumable in MediaManager).
        val type: String?,
        val timestamp: Long,
    )

    @JvmStatic
    fun saveResumePoint(id: String, position: Long, title: String?, album: String?, artist: String?, albumId: String?, coverArtId: String?, type: String?) {
        if (id.isNullOrBlank() || position <= 0L) return
        val pts = getResumePoints()
        pts[id] = ResumePoint(id, position, title, album, artist, albumId, coverArtId, type, System.currentTimeMillis())
        writeResumePoints(pts)
    }

    /** Bulk merge of server bookmarks into the local store - one read + one write, not N. */

    /** Resume position (ms) for a song; 0 if none. */
    @JvmStatic
    fun getResumePoint(id: String): Long {
        return getResumePoints()[id]?.position ?: 0L
    }

    @JvmStatic
    fun clearResumePoint(id: String) {
        val pts = getResumePoints()
        if (pts.remove(id) != null) {
            writeResumePoints(pts)
        }
    }

    /** In-progress items for a "Continue listening" overview, most recent first. */

    private fun getResumePoints(): MutableMap<String, ResumePoint> {
        val raw = App.getInstance().preferences.getString(RESUME_POINTS, null)
        return try {
            when {
                raw.isNullOrBlank() -> mutableMapOf()
                else -> Gson().fromJson(raw, object : TypeToken<MutableMap<String, ResumePoint>>() {}.type)
                    ?: mutableMapOf()
            }
        } catch (_: Exception) {
            mutableMapOf()
        }
    }

    /** Prune + persist. Every writer routes through here, so the cap holds in one place. */
    private fun writeResumePoints(pts: MutableMap<String, ResumePoint>) {
        App.getInstance().preferences.edit()
            .putString(RESUME_POINTS, Gson().toJson(capResumePoints(pts, MAX_RESUME_POINTS)))
            .apply()
    }

	@JvmStatic
    fun getServer(): String? {
        return App.getInstance().preferences.getString(SERVER, null)
    }

    @JvmStatic
    fun setServer(server: String?) {
        App.getInstance().preferences.edit().putString(SERVER, server).apply()
    }

    /**
     * A folder id means nothing on a server that did not issue it, so each server keeps its own.
     *
     * [ACTIVE_MUSIC_FOLDER_ID] stays the ListPreference's key and holds only what that widget is
     * displaying. It is a separate store, and the two agree only because the settings screen
     * copies this value into the widget on every resume.
     */
    private fun activeMusicFolderKey(): String? {
        val serverId = getServerId() ?: return null
        return ACTIVE_MUSIC_FOLDER_ID + "_" + serverId
    }

    /**
     * Null means every library, the default and the behaviour before this setting existed. The
     * ListPreference stores the sentinel "default" for it, same as the language preference.
     */
    @JvmStatic
    fun getActiveMusicFolderId(): String? {
        val key = activeMusicFolderKey() ?: return null
        val stored = App.getInstance().preferences.getString(key, MUSIC_FOLDER_ALL)
        return if (stored == null || stored == MUSIC_FOLDER_ALL) null else stored
    }

    @JvmStatic
    fun setActiveMusicFolderId(musicFolderId: String?) {
        val key = activeMusicFolderKey() ?: return
        App.getInstance().preferences.edit()
            .putString(key, musicFolderId ?: MUSIC_FOLDER_ALL).apply()
    }

    @JvmStatic
    fun getNetworkPingTimeout(): Int {
        return 2
    }


    

    @JvmStatic
    fun getUser(): String? {
        return App.getInstance().preferences.getString(USER, null)
    }

    @JvmStatic
    fun setUser(user: String?) {
        App.getInstance().preferences.edit().putString(USER, user).apply()
    }

    // La contraseña y el token se guardan cifrados con Android Keystore (CredentialCipher).
    @JvmStatic
    fun getPassword(): String? {
        return CredentialCipher.decrypt(App.getInstance().preferences.getString(PASSWORD, null))
    }

    @JvmStatic
    fun setPassword(password: String?) {
        App.getInstance().preferences.edit().putString(PASSWORD, CredentialCipher.encrypt(password)).apply()
    }

    @JvmStatic
    fun getToken(): String? {
        return CredentialCipher.decrypt(App.getInstance().preferences.getString(TOKEN, null))
    }

    @JvmStatic
    fun setToken(token: String?) {
        App.getInstance().preferences.edit().putString(TOKEN, CredentialCipher.encrypt(token)).apply()
    }

    @JvmStatic
    fun getSalt(): String? {
        return App.getInstance().preferences.getString(SALT, null)
    }

    @JvmStatic
    fun setSalt(salt: String?) {
        App.getInstance().preferences.edit().putString(SALT, salt).apply()
    }


    @JvmStatic
    fun getClientCert(): String? {
        return App.getInstance().preferences.getString(CLIENT_CERT, null)
    }

    @JvmStatic
    fun setClientCert(clientCert: String?) {
        App.getInstance().preferences.edit().putString(CLIENT_CERT, clientCert).apply()
    }

    @JvmStatic
    fun getCustomHeaders(): String? {
        // Pueden llevar un Authorization o el token de un proxy: se guardan cifradas como la contraseña.
        return CredentialCipher.decrypt(App.getInstance().preferences.getString(CUSTOM_HEADERS, null))
    }

    @JvmStatic
    fun setCustomHeaders(customHeaders: String?) {
        App.getInstance().preferences.edit().putString(CUSTOM_HEADERS, CredentialCipher.encrypt(customHeaders)).apply()
    }

    @JvmStatic
    fun getServerId(): String? {
        return App.getInstance().preferences.getString(SERVER_ID, null)
    }

    @JvmStatic
    fun setServerId(serverId: String?) {
        App.getInstance().preferences.edit().putString(SERVER_ID, serverId).apply()
    }

    @JvmStatic
    fun isOpenSubsonic(): Boolean {
        return App.getInstance().preferences.getBoolean(OPEN_SUBSONIC, false)
    }

    @JvmStatic
    fun setOpenSubsonic(isOpenSubsonic: Boolean) {
        App.getInstance().preferences.edit().putBoolean(OPEN_SUBSONIC, isOpenSubsonic).apply()
    }

    @JvmStatic
    fun getOpenSubsonicExtensions(): String? {
        return App.getInstance().preferences.getString(OPEN_SUBSONIC_EXTENSIONS, null)
    }

    @JvmStatic
    fun setOpenSubsonicExtensions(extension: List<OpenSubsonicExtension>) {
        App.getInstance().preferences.edit().putString(OPEN_SUBSONIC_EXTENSIONS, Gson().toJson(extension)).apply()
    }









    @JvmStatic
    fun askForOptimization(): Boolean {
        return App.getInstance().preferences.getBoolean(BATTERY_OPTIMIZATION, true)
    }

    @JvmStatic
    fun dontAskForOptimization() {
        App.getInstance().preferences.edit().putBoolean(BATTERY_OPTIMIZATION, false).apply()
    }

    /** Última sección de la barra inferior ("home", "search", "library", "radio"). */
    @JvmStatic
    fun getLastSection(): String? {
        return App.getInstance().preferences.getString(LAST_SECTION, null)
    }

    @JvmStatic
    fun setLastSection(section: String) {
        App.getInstance().preferences.edit().putString(LAST_SECTION, section).apply()
    }

    /** Semilla de la radio de música parecida activa (SimilarRadio.Seed), o null. */
    @JvmStatic
    fun getSimilarRadioSeed(): String? {
        return App.getInstance().preferences.getString(SIMILAR_RADIO_SEED, null)
    }

    @JvmStatic
    fun setSimilarRadioSeed(seed: String?) {
        App.getInstance().preferences.edit().putString(SIMILAR_RADIO_SEED, seed).apply()
    }

    /** Nombre del origen que se está reproduciendo, para "Siguiente de: …" en la cola. */
    @JvmStatic
    fun getQueueContextTitle(): String? {
        return App.getInstance().preferences.getString(QUEUE_CONTEXT_TITLE, null)
    }

    @JvmStatic
    fun setQueueContextTitle(title: String?) {
        App.getInstance().preferences.edit().putString(QUEUE_CONTEXT_TITLE, title).apply()
    }

    @JvmStatic
    fun wasNotificationPermissionAsked(): Boolean {
        return App.getInstance().preferences.getBoolean(NOTIFICATION_PERMISSION_ASKED, false)
    }

    @JvmStatic
    fun setNotificationPermissionAsked() {
        App.getInstance().preferences.edit().putBoolean(NOTIFICATION_PERMISSION_ASKED, true).apply()
    }

    @JvmStatic
    fun getPlaybackSpeed(): Float {
        return App.getInstance().preferences.getFloat(PLAYBACK_SPEED, 1f)
    }

    @JvmStatic
    fun setPlaybackSpeed(playbackSpeed: Float) {
        App.getInstance().preferences.edit().putFloat(PLAYBACK_SPEED, playbackSpeed).apply()
    }

    @JvmStatic
    fun isPlaybackSpeedPitchEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(PLAYBACK_SPEED_PITCH, false)
    }

    @JvmStatic
    fun setPlaybackSpeedPitchEnabled(isEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(PLAYBACK_SPEED_PITCH, isEnabled).apply()
    }

    @JvmStatic
    fun isPlaybackSpeedManualPitchEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(PLAYBACK_SPEED_MANUAL_PITCH, false)
    }

    @JvmStatic
    fun setPlaybackSpeedManualPitchEnabled(isEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(PLAYBACK_SPEED_MANUAL_PITCH, isEnabled).apply()
    }

    @JvmStatic
    fun getPlaybackSpeedManualPitch(): Float {
        return App.getInstance().preferences.getFloat(PLAYBACK_SPEED_MANUAL_PITCH_VALUE, 1f)
    }

    @JvmStatic
    fun setPlaybackSpeedManualPitch(pitch: Float) {
        App.getInstance().preferences.edit().putFloat(PLAYBACK_SPEED_MANUAL_PITCH_VALUE, pitch).apply()
    }

    @JvmStatic
    fun getBitrateVisible(): Boolean {
        return App.getInstance().preferences.getBoolean(BITRATE_VISIBLE, true)
    }

    @JvmStatic
    fun setBitrateVisible(bitrateVisible: Boolean) {
        App.getInstance().preferences.edit().putBoolean(BITRATE_VISIBLE, bitrateVisible).apply()
    }

    @JvmStatic
    fun getQuickActionVisible(): Boolean {
        return App.getInstance().preferences.getBoolean(QUICK_ACTION_VISIBLE, true)
    }

    @JvmStatic
    fun setQuickActionVisible(quickActionVisible: Boolean) {
        App.getInstance().preferences.edit().putBoolean(QUICK_ACTION_VISIBLE, quickActionVisible).apply()
    }

    @JvmStatic
    fun getTrackNumberVisible(): Boolean {
        return false
    }


    @JvmStatic
    fun getAlbumYearVisible(): Boolean {
        return false
    }


    @JvmStatic
    fun isSkipSilenceMode(): Boolean {
        return App.getInstance().preferences.getBoolean(SKIP_SILENCE, false)
    }

    @JvmStatic
    fun setSkipSilenceMode(isSkipSilenceMode: Boolean) {
        App.getInstance().preferences.edit().putBoolean(SKIP_SILENCE, isSkipSilenceMode).apply()
    }

    @JvmStatic
    fun isShuffleModeEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(SHUFFLE_MODE, false)
    }

    @JvmStatic
    fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(SHUFFLE_MODE, shuffleModeEnabled).apply()
    }

    @JvmStatic
    fun getRepeatMode(): Int {
        return App.getInstance().preferences.getInt(REPEAT_MODE, Player.REPEAT_MODE_OFF)
    }

    @JvmStatic
    fun setRepeatMode(repeatMode: Int) {
        App.getInstance().preferences.edit().putInt(REPEAT_MODE, repeatMode).apply()
    }

    @JvmStatic
    fun getImageCacheSize(): Int {
        return 500
    }




    @JvmStatic
    fun getImageSize(): Int {
        return -1
    }

    @JvmStatic
    fun getStreamingCacheSize(): Long {
        return 256L
    }

    @JvmStatic
    fun getMaxBitrateWifi(): String {
        return App.getInstance().preferences.getString(MAX_BITRATE_WIFI, "0")!!
    }

    @JvmStatic
    fun getMaxBitrateMobile(): String {
        // Ahorro de datos: calidad baja con datos móviles, como en Spotify.
        if (isDataSavingMode()) return DATA_SAVER_BITRATE
        return App.getInstance().preferences.getString(MAX_BITRATE_MOBILE, "0")!!
    }

    private const val DATA_SAVER_BITRATE = "48"
    private const val LIMITED_QUALITY_FORMAT = "opus"

    /**
     * Calidad al estilo Spotify: solo se elige la tasa. "Original" (0) pide el archivo sin tocar;
     * con límite se pide Opus, que a tasas bajas suena mejor que MP3. Con format=raw el servidor
     * no recodifica, así que el límite no tendría efecto.
     */
    private fun formatForBitrate(bitrate: String?): String =
        if (bitrate == null || bitrate == "0") "raw" else LIMITED_QUALITY_FORMAT

    @JvmStatic
    fun getAudioTranscodeFormatWifi(): String {
        return formatForBitrate(getMaxBitrateWifi())
    }

    @JvmStatic
    fun getAudioTranscodeFormatMobile(): String {
        return formatForBitrate(getMaxBitrateMobile())
    }


    @JvmStatic
    fun isDownloadWifiOnly(): Boolean {
        return App.getInstance().preferences.getBoolean(DOWNLOAD_WIFI_ONLY, false)
    }

    @JvmStatic
    fun setDownloadWifiOnly(enabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(DOWNLOAD_WIFI_ONLY, enabled).apply()
    }

    @JvmStatic
    fun getRepairedDownloadDatabaseVersion(): Int {
        return App.getInstance().preferences.getInt(DOWNLOAD_DATABASE_REPAIRED, 0)
    }

    @JvmStatic
    fun setDownloadDatabaseRepaired(version: Int) {
        App.getInstance().preferences.edit().putInt(DOWNLOAD_DATABASE_REPAIRED, version).apply()
    }

    @JvmStatic
    fun getDownloadRepairAttempts(): Int {
        return App.getInstance().preferences.getInt(DOWNLOAD_REPAIR_ATTEMPTS, 0)
    }

    @JvmStatic
    fun setDownloadRepairAttempts(attempts: Int) {
        App.getInstance().preferences.edit().putInt(DOWNLOAD_REPAIR_ATTEMPTS, attempts).apply()
    }

    @JvmStatic
    fun getBackfilledAlbumArtistVersion(): Int {
        return App.getInstance().preferences.getInt(ALBUM_ARTIST_BACKFILLED, 0)
    }

    @JvmStatic
    fun setAlbumArtistBackfilled(version: Int) {
        App.getInstance().preferences.edit { putInt(ALBUM_ARTIST_BACKFILLED, version) }
    }

    @JvmStatic
    fun getAlbumArtistAttempts(): Int {
        return App.getInstance().preferences.getInt(ALBUM_ARTIST_ATTEMPTS, 0)
    }

    @JvmStatic
    fun setAlbumArtistAttempts(attempts: Int) {
        App.getInstance().preferences.edit { putInt(ALBUM_ARTIST_ATTEMPTS, attempts) }
    }

    @JvmStatic
    fun getAlbumArtistAttemptsVersion(): Int {
        return App.getInstance().preferences.getInt(ALBUM_ARTIST_ATTEMPTS_VERSION, 0)
    }

    @JvmStatic
    fun setAlbumArtistAttemptsVersion(version: Int) {
        App.getInstance().preferences.edit { putInt(ALBUM_ARTIST_ATTEMPTS_VERSION, version) }
    }

    @JvmStatic
    fun isDataSavingMode(): Boolean {
        return App.getInstance().preferences.getBoolean(DATA_SAVING_MODE, false)
    }

    @JvmStatic
    fun setDataSavingMode(isDataSavingModeEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(DATA_SAVING_MODE, isDataSavingModeEnabled)
                .apply()
    }




    @JvmStatic
    fun setStarredAlbumsSyncEnabled(isStarredSyncEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(
                SYNC_STARRED_ALBUMS_FOR_OFFLINE_USE, isStarredSyncEnabled
        ).apply()
    }

    @JvmStatic
    fun isStarredSyncEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(SYNC_STARRED_TRACKS_FOR_OFFLINE_USE, false)
    }

    @JvmStatic
    fun setStarredSyncEnabled(isStarredSyncEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(
                SYNC_STARRED_TRACKS_FOR_OFFLINE_USE, isStarredSyncEnabled
        ).apply()
    }



    @JvmStatic
    fun getCustomCommandFirstButton(): String? {
        return "[heartID]"
    }

    @JvmStatic
    fun getCustomCommandSecondButton(): String? {
        return "[instantMixID]"
    }

    @JvmStatic
    fun showServerUnreachableDialog(): Boolean {
        return App.getInstance().preferences.getLong(
                SERVER_UNREACHABLE, 0
        ) + 86400000 < System.currentTimeMillis()
    }

    @JvmStatic
    fun setServerUnreachableDatetime() {
        App.getInstance().preferences.edit().putLong(SERVER_UNREACHABLE, System.currentTimeMillis()).apply()
    }


    @JvmStatic
    fun isCornerRoundingEnabled(): Boolean {
        return true
    }

    @JvmStatic
    fun getRoundedCornerSize(): Int {
        return 12
    }



    @JvmStatic
    fun getReplayGainMode(): String? {
        return if (isNormalizeVolume()) "auto" else "disabled"
    }

    private const val NORMALIZE_VOLUME = "normalize_volume"

    private const val SETTINGS_SIMPLIFIED = "settings_simplified_v5"

    /**
     * Una sola vez al actualizar a los ajustes simplificados (fase 5):
     * - Calidad: antes la tasa no tenía efecto con formato "raw" (el de por defecto); ahora una
     *   tasa distinta de 0 recodifica a Opus. Si el formato era "raw", la tasa vuelve a Original
     *   para no cambiar de golpe lo que se oye o se descarga.
     * - Tema: lo elegido antes ya no se puede cambiar desde la app; se vuelve al del sistema.
     * - Caché en la tarjeta SD: ya no se usa; se borra para no dejar espacio ocupado sin forma
     *   de recuperarlo.
     */
    @JvmStatic
    fun migrateSimplifiedSettings(context: Context) {
        val prefs = App.getInstance().preferences
        if (prefs.getBoolean(SETTINGS_SIMPLIFIED, false)) return
        val edit = prefs.edit()
        if (prefs.getString(AUDIO_TRANSCODE_FORMAT_WIFI, "raw") == "raw") edit.putString(MAX_BITRATE_WIFI, "0")
        if (prefs.getString(AUDIO_TRANSCODE_FORMAT_MOBILE, "raw") == "raw") edit.putString(MAX_BITRATE_MOBILE, "0")
        if (!prefs.getBoolean(AUDIO_TRANSCODE_DOWNLOAD, false)
            || prefs.getString(AUDIO_TRANSCODE_FORMAT_DOWNLOAD, "raw") == "raw") {
            edit.putString(MAX_BITRATE_DOWNLOAD, "0")
        }
        edit.remove(THEME)
        val cacheOnSdCard = prefs.getString(STREAMING_CACHE_STORAGE, "0") == "1"
        edit.putString(STREAMING_CACHE_STORAGE, "0")
        edit.putBoolean(SETTINGS_SIMPLIFIED, true).apply()

        if (cacheOnSdCard) {
            val appContext = context.applicationContext
            Thread {
                try {
                    appContext.getExternalFilesDirs(null).getOrNull(1)
                        ?.let { java.io.File(it, "streaming_cache").deleteRecursively() }
                } catch (e: Exception) {
                    Log.w("Preferences", "No se pudo borrar la caché de la tarjeta SD", e)
                }
            }.start()
        }
    }

    private const val OBSOLETE_KEYS_CLEANED = "obsolete_keys_cleaned_v6"

    /**
     * Una sola vez: borra claves de funciones y ajustes quitados (dirección local, Android Auto
     * configurable, sincronización de cola, precarga, tema, etc.) para que no quede nada guardado
     * que ya no se pueda ver ni cambiar.
     */
    @JvmStatic
    fun cleanObsoleteKeys() {
        val prefs = App.getInstance().preferences
        // Fase 7: sin contraseña en claro. Fuera de la lista de abajo porque esa ya se aplicó.
        if (prefs.contains(LOW_SECURITY)) prefs.edit().remove(LOW_SECURITY).apply()
        // Cabeceras guardadas antes de cifrarlas: se cifran una vez.
        prefs.getString(CUSTOM_HEADERS, null)?.let { stored ->
            if (!CredentialCipher.isEncrypted(stored)) {
                prefs.edit().putString(CUSTOM_HEADERS, CredentialCipher.encrypt(stored)).apply()
            }
        }
        if (prefs.getBoolean(OBSOLETE_KEYS_CLEANED, false)) return
        val obsolete = listOf(
            "local_address", "in_use_server_address", "next_server_switch",
            "androidauto_first_tab", "androidauto_second_tab", "androidauto_third_tab", "androidauto_fourth_tab",
            "androidauto_home_view", "androidauto_album_view", "androidauto_playlist_view", "androidauto_radio_view",
            "androidauto_shuffle_genre_songs", "androidauto_shuffle_starred_tracks", "androidauto_shuffle_playlists",
            "androidauto_shuffle_downloaded_tracks", "androidauto_starred_for_made_for_you",
            "queue_syncing", "precache_tracks_count", "precache_wifi_only", "song_preload_buffer",
            "streaming_cache_size", "image_cache_size", "image_size", "wifi_only", "always_on_display",
            "enable_drawer_on_portrait", "hide_bottom_navbar_on_portrait", "rounded_corner", "rounded_corner_size",
            "tile_size", "landscape_items_per_row", "dark_theme_black", "color_accent", "dynamic_color_accent",
            "dark_theme_style", "replay_gain_prevent_clipping", "loudness_preamp", "audio_transcode_priority",
            "audio_transcode_download_priority", "skip_min_star_rating", "min_star_rating",
            "audio_quality_per_item", "song_rating_per_item", "rating_per_item", "track_number_visible",
            "album_year_visible", "custom_command_first_button", "custom_command_second_button",
            "album_detail", "artist_sort_by_album_count", "sort_search_chronologically",
            "radio_section_visibility", "mini_shuffle_button_visibility", "network_ping_timeout_base",
            "fallback_to_random_tracks", "number_tracks_keep_in_queue", "allow_playlist_duplicates",
            "sync_starred_albums_for_offline_use", "sync_starred_artists_for_offline_use", "home_sector_list"
        )
        val edit = prefs.edit()
        obsolete.forEach { edit.remove(it) }
        edit.putBoolean(OBSOLETE_KEYS_CLEANED, true).apply()
    }

    @JvmStatic
    fun isNormalizeVolume(): Boolean {
        val prefs = App.getInstance().preferences
        if (prefs.contains(NORMALIZE_VOLUME)) return prefs.getBoolean(NORMALIZE_VOLUME, false)
        return prefs.getString(REPLAY_GAIN_MODE, "disabled") != "disabled"
    }

    @JvmStatic
    fun isReplayGainPreventClipping(): Boolean {
        return true
    }

    @JvmStatic
    fun getLoudnessPreamp(): Float {
        return 0f
    }


    @JvmStatic
    fun isServerPrioritized(): Boolean {
        return false
    }



    @JvmStatic
    fun getDownloadStoragePreference(): Int {
        return App.getInstance().preferences.getString(DOWNLOAD_STORAGE, "0")!!.toInt()
    }

    @JvmStatic
    fun setDownloadStoragePreference(storagePreference: Int) {
        return App.getInstance().preferences.edit().putString(
                DOWNLOAD_STORAGE,
                storagePreference.toString()
        ).apply()
    }

    @JvmStatic
    fun getDownloadDirectoryUri(): String? {
        return App.getInstance().preferences.getString(DOWNLOAD_DIRECTORY_URI, null)
    }

    @JvmStatic
    fun setDownloadDirectoryUri(uri: String?) {
        val current = App.getInstance().preferences.getString(DOWNLOAD_DIRECTORY_URI, null)
        if (current != uri) {
            ExternalDownloadMetadataStore.clear()
        }
        App.getInstance().preferences.edit().putString(DOWNLOAD_DIRECTORY_URI, uri).apply()
    }

    @JvmStatic
    fun getDefaultDownloadViewType(): String {
        return App.getInstance().preferences.getString(
                DEFAULT_DOWNLOAD_VIEW_TYPE,
                Constants.DOWNLOAD_TYPE_TRACK
        )!!
    }

    @JvmStatic
    fun setDefaultDownloadViewType(viewType: String) {
        return App.getInstance().preferences.edit().putString(
                DEFAULT_DOWNLOAD_VIEW_TYPE,
                viewType
        ).apply()
    }

    @JvmStatic
    fun preferTranscodedDownload(): Boolean {
        return getBitrateTranscodedDownload() != "0"
    }

    @JvmStatic
    fun isServerPrioritizedInTranscodedDownload(): Boolean {
        return false
    }

    @JvmStatic
    fun getBitrateTranscodedDownload(): String {
        return App.getInstance().preferences.getString(MAX_BITRATE_DOWNLOAD, "0")!!
    }

    @JvmStatic
    fun getAudioTranscodeFormatTranscodedDownload(): String {
        return formatForBitrate(getBitrateTranscodedDownload())
    }

    @JvmStatic
    fun isScrobblingEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(SCROBBLING, true)
    }

    @JvmStatic
    fun getMinStarRatingAccepted(): Int {
        return 0
    }


    @JvmStatic
    fun showAudioQuality(): Boolean {
        return false
    }





    
    // Off until the user turns them on, so an update starts nothing on the local network by itself.

    @JvmStatic
    fun isContinuousPlayEnabled(): Boolean {
        return App.getInstance().preferences.getBoolean(CONTINUOUS_PLAY, true)
    }

    @JvmStatic
    fun getNumberOfTracksKeepInQueue(): Int {
        return 30 - 1
    }



    @JvmStatic
    fun setLastInstantMix() {
        App.getInstance().preferences.edit().putLong(LAST_INSTANT_MIX, System.currentTimeMillis()).apply()
    }

    @JvmStatic
    fun isInstantMixUsable(): Boolean {
        return App.getInstance().preferences.getLong(
                LAST_INSTANT_MIX, 0
        ) + 10000 < System.currentTimeMillis()
    }


    @JvmStatic
    fun allowPlaylistDuplicates(): Boolean {
        return false
    }

    @JvmStatic
    fun getHomeSortPlaylists(): String {
        val stored = App.getInstance().preferences.getString(HOME_SORT_PLAYLISTS, DEFAULT_HOME_SORT_PLAYLISTS_SORT_ORDER)
        // «Fijadas» ya no existe (21 dic 2026): un valor guardado antiguo vuelve al orden por nombre.
        return if (stored == null || stored == Constants.PLAYLIST_ORDER_BY_PINNED) DEFAULT_HOME_SORT_PLAYLISTS_SORT_ORDER else stored
    }

    @JvmStatic
    fun setHomeSortPlaylists(sortOrder: String) {
        App.getInstance().preferences.edit().putString(HOME_SORT_PLAYLISTS, sortOrder).apply()
    }

    @JvmStatic
    fun showAlbumDetail(): Boolean {
        return false
    }
    
    @JvmStatic
    fun getAlbumSortOrder(): String {
        return App.getInstance().preferences.getString(ALBUM_SORT_ORDER, DEFAULT_ALBUM_SORT_ORDER) ?: DEFAULT_ALBUM_SORT_ORDER
    }

    @JvmStatic
    fun setAlbumSortOrder(sortOrder: String) {
        App.getInstance().preferences.edit().putString(ALBUM_SORT_ORDER, sortOrder).apply()
    }

    @JvmStatic
    fun getArtistSortOrder(): String {
        return Constants.ARTIST_ORDER_BY_NAME
    }

    @JvmStatic
    fun isSearchSortingChronologicallyEnabled(): Boolean {
        return false
    }

    @JvmStatic
    fun getArtistDisplayBiography(): Boolean {
        return App.getInstance().preferences.getBoolean(ARTIST_DISPLAY_BIOGRAPHY, true)
    }

    @JvmStatic
    fun setArtistDisplayBiography(displayBiographyEnabled: Boolean) {
        App.getInstance().preferences.edit().putBoolean(ARTIST_DISPLAY_BIOGRAPHY, displayBiographyEnabled).apply()
    }

    @JvmStatic
    fun getTileSize(): Int {
        return 2
    }







	











    @JvmStatic
    fun getTheme(): String {
        return "default"
    }

    @JvmStatic
    fun setTheme(theme: String) {
        App.getInstance().preferences.edit().putString(THEME, theme).apply()
    }

    @JvmStatic
    fun isDynamicColorAccent(): Boolean {
        return false
    }


    @JvmStatic
    fun isDarkThemeBlack(): Boolean {
        return false
    }


    @JvmStatic
    fun getColorAccent(): String {
        return "BRAND"
    }

}

/**
 * Keep only the [max] most recently touched resume points, in place. Pure, so it is unit-tested
 * without SharedPreferences. Shared by every writer through [Preferences.writeResumePoints].
 */
internal fun capResumePoints(
    points: MutableMap<String, Preferences.ResumePoint>,
    max: Int
): MutableMap<String, Preferences.ResumePoint> {
    if (points.size <= max) return points
    val keep = points.entries.sortedByDescending { it.value.timestamp }.take(max)
    points.clear()
    for (entry in keep) points[entry.key] = entry.value
    return points
}
