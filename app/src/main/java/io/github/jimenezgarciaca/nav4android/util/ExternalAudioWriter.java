package io.github.jimenezgarciaca.nav4android.util;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;
import android.webkit.MimeTypeMap;

import androidx.core.app.NotificationCompat;
import androidx.documentfile.provider.DocumentFile;
import androidx.media3.common.MediaItem;

import io.github.jimenezgarciaca.nav4android.database.AppDatabase;
import io.github.jimenezgarciaca.nav4android.model.Download;
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository;
import io.github.jimenezgarciaca.nav4android.service.DownloadProgressState;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import androidx.media3.common.util.UnstableApi;

@UnstableApi
public class ExternalAudioWriter {

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();

    public static boolean isPending(String mediaId) {
        return PENDING.contains(mediaId);
    }
    private static final int BUFFER_SIZE = 8192;
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 60_000;

    // One-off error notification IDs — distinct from Path A (1, 2) and Path B (1012, 1013)
    private static final int NO_FOLDER_NOTIFICATION_ID = 1010;
    private static final int FOLDER_ERROR_NOTIFICATION_ID = 1009;

    private ExternalAudioWriter() {
    }

    private static DocumentFile findFile(DocumentFile dir, String fileName) {
        String normalized = ExternalAudioReader.normalizeForComparison(fileName);
        for (DocumentFile file : dir.listFiles()) {
            if (file.isDirectory()) continue;
            String existing = file.getName();
            if (existing != null && ExternalAudioReader.normalizeForComparison(existing).equals(normalized)) {
                return file;
            }
        }
        return null;
    }

    /** El fichero de esta carpeta al que apunta la fila de la canción, si sigue existiendo. */
    private static DocumentFile findOwnFile(Context context, String songId, String treeUri) {
        Download row = AppDatabase.getInstance().downloadDao().getOne(songId);
        String uri = row != null ? row.getDownloadUri() : null;
        if (uri == null || !uri.startsWith("content:")) return null;
        Uri fileUri = Uri.parse(uri);
        if (!ExternalAudioReader.inFolder(fileUri, treeUri)) return null;
        DocumentFile file = DocumentFile.fromSingleUri(context, fileUri);
        return file != null && file.exists() ? file : null;
    }

    private static String metadataKeyOf(DocumentFile file) {
        String name = file.getName();
        return name != null ? ExternalAudioReader.normalizeForComparison(name.replaceFirst("\\.[^\\.]+$", "")) : null;
    }

    /** El fichero ya escrito vale si su tamaño coincide con el del servidor o, sin él, con el apuntado. */
    private static boolean matches(DocumentFile file, String metadataKey, long remoteLength) {
        long localLength = file.length();
        if (remoteLength > 0) return localLength == remoteLength;
        Long recordedSize = ExternalDownloadMetadataStore.getSize(metadataKey);
        return recordedSize != null && localLength == recordedSize;
    }

    private static void keepExisting(Context context, DocumentFile file, String metadataKey, Child child, String playlistId, String playlistName) {
        ExternalDownloadMetadataStore.recordSize(metadataKey, file.length());
        recordDownload(child, file.getUri(), playlistId, playlistName);
        ExternalAudioReader.refreshCacheAsync();
        // Already exists — count as a quiet skip so progress resolves correctly
        DownloadProgressState.getInstance().onSkipped(context);
    }

    public static void downloadToUserDirectory(Context context, Child child) {
        downloadToUserDirectory(context, child, null, null);
    }

    public static void downloadToUserDirectory(Context context, Child child, String playlistId, String playlistName) {
        if (context == null || child == null) return;
        Context appContext = context.getApplicationContext();
        MediaItem mediaItem = MappingUtil.mapDownload(child);
        String fallbackName = child.getTitle() != null ? child.getTitle() : child.getId();

        // Register with the progress tracker BEFORE submitting to the executor so the
        // total count is accurate even when many tracks are enqueued in rapid succession.
        DownloadProgressState.getInstance().onEnqueue(appContext);

        PENDING.add(child.getId());
        EXECUTOR.execute(() -> {
            try {
                performDownload(appContext, mediaItem, fallbackName, child, playlistId, playlistName);
            } finally {
                PENDING.remove(child.getId());
            }
        });
    }

    private static void performDownload(Context context, MediaItem mediaItem, String fallbackName, Child child, String playlistId, String playlistName) {
        DownloadProgressState.getInstance().setCurrentTrackTitle(
                child.getTitle() != null ? child.getTitle() : fallbackName);

        String uriString = Preferences.getDownloadDirectoryUri();
        if (uriString == null) {
            notifyUnavailable(context);
            DownloadProgressState.getInstance().onFailed(context);
            return;
        }

        DocumentFile directory = DocumentFile.fromTreeUri(context, Uri.parse(uriString));
        if (directory == null || !directory.canWrite()) {
            DownloadProgressState.getInstance().onFailed(context);
            notifyFolderError(context);
            return;
        }

        // Mismo nombre que lee ExternalAudioReader.
        String baseName = ExternalAudioReader.baseName(child);
        if (ExternalAudioReader.sanitizeFileName(baseName).isEmpty()) baseName = "download";
        String metadataKey = null;

        Uri mediaUri = mediaItem != null && mediaItem.requestMetadata != null
                ? mediaItem.requestMetadata.mediaUri
                : null;
        if (mediaUri == null) {
            DownloadProgressState.getInstance().onFailed(context);
            return;
        }

        String scheme = mediaUri.getScheme() != null ? mediaUri.getScheme().toLowerCase(Locale.ROOT) : "";

        HttpURLConnection connection = null;
        DocumentFile sourceDocument = null;
        File sourceFile = null;
        long remoteLength = -1;
        String mimeType = null;
        DocumentFile targetFile = null;

        try {
            if (scheme.equals("http") || scheme.equals("https")) {
                // Adds the server's custom headers, following redirects itself so they never
                // reach another host.
                connection = ServerHeaders.openConnectionForActiveServer(mediaUri.toString(), c -> {
                    c.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    c.setReadTimeout(READ_TIMEOUT_MS);
                    c.setRequestProperty("Accept-Encoding", "identity");
                });
                connection.connect();

                int responseCode = connection.getResponseCode();
                if (responseCode >= HttpURLConnection.HTTP_BAD_REQUEST) {
                    DownloadProgressState.getInstance().onFailed(context);
                    return;
                }

                mimeType = connection.getContentType();
                remoteLength = connection.getContentLengthLong();
            } else if (scheme.equals("content")) {
                sourceDocument = DocumentFile.fromSingleUri(context, mediaUri);
                mimeType = context.getContentResolver().getType(mediaUri);
                if (sourceDocument != null) {
                    remoteLength = sourceDocument.length();
                }
            } else if (scheme.equals("file")) {
                String path = mediaUri.getPath();
                if (path != null) {
                    sourceFile = new File(path);
                    if (sourceFile.exists()) {
                        remoteLength = sourceFile.length();
                    }
                }
                String ext = MimeTypeMap.getFileExtensionFromUrl(mediaUri.toString());
                if (ext != null && !ext.isEmpty()) {
                    mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                }
            } else {
                DownloadProgressState.getInstance().onFailed(context);
                return;
            }

            if (mimeType == null || mimeType.isEmpty()) {
                mimeType = "application/octet-stream";
            }

            String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType);
            if ((extension == null || extension.isEmpty()) && sourceDocument != null && sourceDocument.getName() != null) {
                String name = sourceDocument.getName();
                int dot = name.lastIndexOf('.');
                if (dot >= 0 && dot < name.length() - 1) {
                    extension = name.substring(dot + 1);
                }
            }
            if ((extension == null || extension.isEmpty()) && sourceFile != null) {
                String name = sourceFile.getName();
                int dot = name.lastIndexOf('.');
                if (dot >= 0 && dot < name.length() - 1) {
                    extension = name.substring(dot + 1);
                }
            }
            if (extension == null || extension.isEmpty()) {
                String suffix = child.getSuffix();
                if (suffix != null && !suffix.isEmpty()) {
                    extension = suffix;
                } else {
                    extension = "bin";
                }
            }

            // Primero el fichero de la fila de esta canción: puede llevar otro nombre o extensión.
            DocumentFile ownFile = findOwnFile(context, child.getId(), uriString);
            // Si otra fila apunta al mismo fichero (choque de versiones anteriores), no se sabe de
            // quién es: ni se da por bueno ni se borra, y esta canción va con su id.
            if (ownFile != null && !ExternalAudioReader.ownedByAnother(ownFile.getUri(), child.getId())) {
                String ownKey = metadataKeyOf(ownFile);
                if (matches(ownFile, ownKey, remoteLength)) {
                    keepExisting(context, ownFile, ownKey, child, playlistId, playlistName);
                    return;
                }
                ownFile.delete();
                ExternalDownloadMetadataStore.remove(ownKey);
            }

            String fileBase = baseName;
            DocumentFile existingFile = findFile(directory, ExternalAudioReader.sanitizeFileName(fileBase) + "." + extension);
            // Otra canción con el mismo "artista - título (álbum)" ya tiene ese fichero: borrarlo la
            // dejaba sin descarga. Esta lleva su id en el nombre; los ficheros sin choque no cambian.
            if (existingFile != null && ExternalAudioReader.ownedByAnother(existingFile.getUri(), child.getId())) {
                fileBase = ExternalAudioReader.withId(baseName, child.getId());
                existingFile = findFile(directory, ExternalAudioReader.sanitizeFileName(fileBase) + "." + extension);
            }
            metadataKey = ExternalAudioReader.normalizeForComparison(fileBase);
            String fileName = ExternalAudioReader.sanitizeFileName(fileBase) + "." + extension;

            if (existingFile != null && existingFile.exists()) {
                if (matches(existingFile, metadataKey, remoteLength)) {
                    keepExisting(context, existingFile, metadataKey, child, playlistId, playlistName);
                    return;
                }
                existingFile.delete();
                ExternalDownloadMetadataStore.remove(metadataKey);
            }

            targetFile = directory.createFile(mimeType, fileName);
            if (targetFile == null) {
                DownloadProgressState.getInstance().onFailed(context);
                return;
            }

            Uri targetUri = targetFile.getUri();
            try (InputStream in = openInputStream(context, mediaUri, scheme, connection, sourceFile);
                 OutputStream out = context.getContentResolver().openOutputStream(targetUri)) {
                if (out == null) {
                    targetFile.delete();
                    ExternalDownloadMetadataStore.remove(metadataKey);
                    DownloadProgressState.getInstance().onFailed(context);
                    return;
                }

                byte[] buffer = new byte[BUFFER_SIZE];
                int len;
                long total = 0;
                long lastProgressMs = 0;
                while ((len = in.read(buffer)) != -1) {
                    out.write(buffer, 0, len);
                    total += len;
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastProgressMs > 500) {
                        DownloadProgressState.getInstance().reportBytesProgress(context, total);
                        lastProgressMs = now;
                    }
                }
                out.flush();

                if (total <= 0) {
                    targetFile.delete();
                    ExternalDownloadMetadataStore.remove(metadataKey);
                    DownloadProgressState.getInstance().onFailed(context);
                    return;
                }

                if (remoteLength > 0 && total != remoteLength) {
                    targetFile.delete();
                    ExternalDownloadMetadataStore.remove(metadataKey);
                    DownloadProgressState.getInstance().onFailed(context);
                    return;
                }

                ExternalDownloadMetadataStore.recordSize(metadataKey, total);
                recordDownload(child, targetUri, playlistId, playlistName);
                DownloadProgressState.getInstance().onSuccess(context);
                ExternalAudioReader.refreshCacheAsync();
            }
        } catch (Exception e) {
            // Solo se olvida el tamaño del fichero que se estaba escribiendo: el de otro sigue valiendo.
            if (targetFile != null) {
                targetFile.delete();
                ExternalDownloadMetadataStore.remove(metadataKey);
            }
            DownloadProgressState.getInstance().onFailed(context);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * Shown only when the user hasn't set a download folder at all — this is a one-off
     * actionable notification that remains separate from the progress flow because the
     * user needs to take action in Settings before anything else can proceed.
     */
    private static void notifyUnavailable(Context context) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        Intent settingsIntent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.getPackageName(), null));
        PendingIntent openSettings = PendingIntent.getActivity(context, 0, settingsIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID)
                .setContentTitle("No download folder set")
                .setContentText("Tap to set one in settings")
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .setContentIntent(openSettings)
                .setAutoCancel(true);

        manager.notify(NO_FOLDER_NOTIFICATION_ID, builder.build());
    }

    /**
     * Shown only when the download folder exists but is not writable — separate from the
     * progress flow since it indicates a setup problem the user must resolve.
     */
    private static void notifyFolderError(Context context) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID)
                .setContentTitle("Download folder error")
                .setContentText("Cannot write to the selected folder")
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .setAutoCancel(true);
        manager.notify(FOLDER_ERROR_NOTIFICATION_ID, builder.build());
    }

    private static void recordDownload(Child child, Uri fileUri, String playlistId, String playlistName) {
        if (child == null) return;

        Download download = new Download(child);
        MusicUtil.applyTranscodedDownloadMetadata(download);
        download.setDownloadState(1);
        download.setPlaylistId(playlistId);
        download.setPlaylistName(playlistName);

        if (fileUri != null) {
            download.setDownloadUri(fileUri.toString());
        }

        // Volver a descargarla desde un álbum no le quita la lista con la que se bajó.
        if (playlistId == null) {
            Download existing = AppDatabase.getInstance().downloadDao().getOne(child.getId());
            if (existing != null) {
                download.setPlaylistId(existing.getPlaylistId());
                download.setPlaylistName(existing.getPlaylistName());
            }
        }

        new DownloadRepository().insert(download);
    }

    private static InputStream openInputStream(Context context,
                                               Uri mediaUri,
                                               String scheme,
                                               HttpURLConnection connection,
                                               File sourceFile) throws IOException {
        switch (scheme) {
            case "http":
            case "https":
                if (connection == null) {
                    throw new IOException("Connection not initialized");
                }
                return connection.getInputStream();
            case "content":
                InputStream contentStream = context.getContentResolver().openInputStream(mediaUri);
                if (contentStream == null) {
                    throw new IOException("Cannot open content stream");
                }
                return contentStream;
            case "file":
                if (sourceFile == null || !sourceFile.exists()) {
                    throw new IOException("Missing source file");
                }
                return new FileInputStream(sourceFile);
            default:
                throw new IOException("Unsupported scheme " + scheme);
        }
    }
}
