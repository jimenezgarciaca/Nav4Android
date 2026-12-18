package io.github.jimenezgarciaca.nav4android.service;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.Log;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.exoplayer.offline.Download;
import androidx.media3.exoplayer.offline.DownloadCursor;
import androidx.media3.exoplayer.offline.DownloadIndex;
import androidx.media3.exoplayer.offline.DownloadManager;
import androidx.media3.exoplayer.offline.DownloadRequest;
import androidx.media3.exoplayer.offline.DownloadService;

import io.github.jimenezgarciaca.nav4android.database.AppDatabase;
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository;
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil;
import io.github.jimenezgarciaca.nav4android.util.MusicUtil;
import io.github.jimenezgarciaca.nav4android.subsonic.utils.StringUtil;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@UnstableApi
public class DownloaderManager {
    private static final String TAG = "DownloaderManager";

    private final Context context;
    private final DownloadIndex downloadIndex;

    // Lo escribe el servicio de descargas y lo leen la interfaz y otros hilos.
    private static final Map<String, Download> downloads = new ConcurrentHashMap<>();
    // Handed to the service and not yet finished, the map above only learns of a download once it completes.
    private static final Set<String> requested = ConcurrentHashMap.newKeySet();

    /**
     * @param loadIndex false cuando el índice se está vaciando (cambio de almacenamiento al arrancar):
     *                  sus entradas ya no valen y harían pasar por descargadas canciones que no lo están.
     */
    public DownloaderManager(Context context, DownloadManager downloadManager, boolean loadIndex) {
        this.context = context.getApplicationContext();

        downloads.clear();
        downloadIndex = downloadManager.getDownloadIndex();

        if (loadIndex) loadDownloads();
    }

    // Sin DownloadHelper: para un fichero progresivo solo copiaba uri y tipo, y creaba los
    // renderizadores de cada canción sin liberarlos nunca.
    private static DownloadRequest buildDownloadRequest(MediaItem mediaItem, Uri uri) {
        String mimeType = mediaItem.localConfiguration != null ? mediaItem.localConfiguration.mimeType : null;
        return new DownloadRequest.Builder(mediaItem.mediaId, uri)
                .setMimeType(mimeType)
                .setData(Util.getUtf8Bytes(mediaItem.mediaId))
                .build();
    }

    /** Descarga completa. Las que están en cola o borrándose no cuentan. */
    public boolean isDownloaded(String mediaId) {
        @Nullable Download download = downloads.get(mediaId);
        return download != null && download.state == Download.STATE_COMPLETED;
    }

    public boolean isDownloaded(MediaItem mediaItem) {
        return isDownloaded(mediaItem.mediaId);
    }

    /** Alguna descargada o pendiente, para ofrecer quitarlas (también se cancela lo pendiente). */
    public boolean areDownloaded(List<MediaItem> mediaItems) {
        return mediaItems.stream().anyMatch(item -> isDownloaded(item.mediaId) || isRequested(item.mediaId));
    }

    /** Pedida y aún sin terminar, en esta sesión o en cola desde una anterior. */
    public boolean isRequested(String mediaId) {
        if (requested.contains(mediaId)) return true;
        @Nullable Download download = downloads.get(mediaId);
        if (download == null) return false;
        switch (download.state) {
            case Download.STATE_QUEUED:
            case Download.STATE_DOWNLOADING:
            case Download.STATE_RESTARTING:
            case Download.STATE_STOPPED:
                return true;
            default:
                return false;
        }
    }

    /**
     * Pide la descarga al servicio. Devuelve false solo si el servicio no aceptó el arranque; una
     * canción ya descargada o pedida no se vuelve a pedir y cuenta como hecha.
     */
    public boolean download(MediaItem mediaItem, io.github.jimenezgarciaca.nav4android.model.Download download) {
        String id = mediaItem.mediaId;

        // Volver a pedirla reescribía la fila en estado 0 (fuera de Descargas y, sin red, sin
        // poder sonar), perdía su lista y, con otra calidad, la bajaba otra vez dejando huérfano lo viejo.
        if (isDownloaded(id)) {
            keepRow(id, download);
            return true;
        }
        if (isRequested(id)) return true;
        if (DownloadUtil.isStorageChangePending(context)) {
            notifyRestartNeeded();
            return false;
        }

        Uri uri = mediaItem.localConfiguration != null ? mediaItem.localConfiguration.uri : mediaItem.requestMetadata.mediaUri;
        if (uri == null) {
            Log.w(TAG, "No download uri for " + id);
            return false;
        }

        MusicUtil.applyTranscodedDownloadMetadata(download);
        // Sin credenciales en los dos sitios: el índice de Media3 y la fila guardarían el token en
        // claro. Tienen que coincidir: la dirección de la fila es la clave con la que se busca la
        // canción en la caché de descargas al reproducirla. DownloadUtil.withServerAuth las añade
        // al hacer la petición.
        Uri requestUri = Uri.parse(StringUtil.withoutCredentials(uri.toString()));
        download.setDownloadUri(requestUri.toString());
        DownloadRequest request = buildDownloadRequest(mediaItem, requestUri);
        // Marked before the send so a completion racing this call cannot leave the id behind.
        if (!requested.add(id)) return true;
        getDownloadRepository().insertKeepingCompleted(download);
        try {
            DownloadService.sendAddDownload(context, DownloaderService.class, request, false);
        } catch (IllegalStateException e) {
            requested.remove(id);
            getDownloadRepository().deleteFailed(id);
            Log.w(TAG, "Download service not started for " + id, e);
            return false;
        }
        return true;
    }

    private static long lastRestartNotice = 0L;

    /** Un solo aviso por tanda: el almacenamiento de descargas cambia al reiniciar la app. */
    private void notifyRestartNeeded() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastRestartNotice < 3000L) return;
        lastRestartNotice = now;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                android.widget.Toast.makeText(context, io.github.jimenezgarciaca.nav4android.R.string.download_storage_dialog_sub_summary,
                        android.widget.Toast.LENGTH_LONG).show());
    }

    public int download(List<MediaItem> mediaItems, List<io.github.jimenezgarciaca.nav4android.model.Download> downloads) {
        int sent = 0;
        for (int counter = 0; counter < mediaItems.size(); counter++) {
            if (download(mediaItems.get(counter), downloads.get(counter))) sent++;
        }
        return sent;
    }

    /**
     * Ya descargada: la fila se deja como está (con su lista, si la tiene). Si falta (tabla borrada),
     * se rehace con la uri de la descarga, que es la que la caché reconoce.
     */
    private void keepRow(String id, io.github.jimenezgarciaca.nav4android.model.Download download) {
        @Nullable Download completed = downloads.get(id);
        if (completed == null) return;

        String uri = completed.request.uri.toString();
        download.setDownloadState(1);
        download.setDownloadUri(uri);
        Uri parsed = completed.request.uri;
        if (!parsed.isOpaque()) {
            MusicUtil.applyTranscodeMetadata(download, parsed.getQueryParameter("format"), parsed.getQueryParameter("maxBitRate"));
        }

        DownloadRepository repository = getDownloadRepository();
        repository.insertIfAbsent(download);
        // Una fila que quedó en estado 0 (proceso muerto al terminar) vuelve a Descargas.
        repository.update(id);
        if (download.getPlaylistId() != null) {
            repository.setPlaylistIfMissing(id, download.getPlaylistId(), download.getPlaylistName());
        }
    }

    public void remove(MediaItem mediaItem, io.github.jimenezgarciaca.nav4android.model.Download download) {
        remove(mediaItem.mediaId);
    }

    public void remove(String id) {
        try {
            DownloadService.sendRemoveDownload(context, DownloaderService.class, id, false);
        } catch (IllegalStateException e) {
            Log.w(TAG, "Download service not started to remove " + id, e);
        }
        deleteDatabase(id);
        downloads.remove(id);
        requested.remove(id);
    }

    public void remove(List<MediaItem> mediaItems, List<io.github.jimenezgarciaca.nav4android.model.Download> downloads) {
        for (int counter = 0; counter < mediaItems.size(); counter++) {
            remove(mediaItems.get(counter), downloads.get(counter));
        }
    }

    /** Puede llamarse desde cualquier hilo; el borrado de bytes va aparte. */
    public void removeAll() {
        try {
            DownloadService.sendRemoveAllDownloads(context, DownloaderService.class, false);
        } catch (IllegalStateException e) {
            Log.w(TAG, "Download service not started to remove all", e);
        }
        deleteAllDatabase();
        downloads.clear();
        requested.clear();
        DownloadUtil.clearDownloadCacheAsync(context);
    }

    private void loadDownloads() {
        try (DownloadCursor loadedDownloads = downloadIndex.getDownloads()) {
            while (loadedDownloads.moveToNext()) {
                Download download = loadedDownloads.getDownload();
                downloads.put(download.request.id, download);
            }
        } catch (IOException e) {
            Log.w(TAG, "Failed to query downloads", e);
            return;
        }

        for (io.github.jimenezgarciaca.nav4android.model.Download orphan : getDownloadRepository().getFailedDownloads()) {
            @Nullable Download inIndex = downloads.get(orphan.getId());
            if (inIndex == null && !requested.contains(orphan.getId())) {
                getDownloadRepository().deleteFailed(orphan.getId());
            } else if (inIndex != null && inIndex.state == Download.STATE_COMPLETED) {
                // Terminó, pero el proceso murió antes de marcar la fila: sin esto no saldría nunca en Descargas.
                updateDatabase(orphan.getId());
            }
        }
    }

    /** Lee la tabla: llamar fuera del hilo principal. */
    public static String getDownloadNotificationMessage(String id) {
        io.github.jimenezgarciaca.nav4android.model.Download download = AppDatabase.getInstance().downloadDao().getOne(id);
        return download != null ? download.getTitle() : null;
    }

    public static void updateRequestDownload(Download download) {
        updateDatabase(download.request.id);
        downloads.put(download.request.id, download);
        requested.remove(download.request.id);
    }

    public static void removeRequestDownload(Download download) {
        // Lo quitó el gestor de descargas: una fila de la carpeta propia con el mismo id se queda.
        getDownloadRepository().deleteInternalById(download.request.id);
        downloads.remove(download.request.id);
        requested.remove(download.request.id);
    }

    public static void failRequestDownload(Download download) {
        if (download == null) return;
        getDownloadRepository().deleteFailed(download.request.id);
        downloads.remove(download.request.id);
        requested.remove(download.request.id);
    }

    private static DownloadRepository getDownloadRepository() {
        return new DownloadRepository();
    }

    private static void deleteDatabase(String id) {
        getDownloadRepository().delete(id);
    }

    private static void deleteAllDatabase() {
        getDownloadRepository().deleteAll();
    }

    private static void updateDatabase(String id) {
        getDownloadRepository().update(id);
    }
}
