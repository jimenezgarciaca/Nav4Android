package io.github.jimenezgarciaca.nav4android.util;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.signature.ObjectKey;
import io.github.jimenezgarciaca.nav4android.App;
import io.github.jimenezgarciaca.nav4android.subsonic.utils.StringUtil;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public class RadioCoverArtDownloader {
    private static final String TAG = "RadioCoverArtDownloader";
    private static final String COVER_DIR = "radio_covers";
    private static final ExecutorService executor = Executors.newFixedThreadPool(2);
    /** Una carátula mayor no es una carátula: se descarta en vez de llenar el almacenamiento. */
    private static final long MAX_COVER_BYTES = 10L * 1024 * 1024;
    /** Identificadores que ya son un nombre de fichero seguro (los de siempre: UUID, local_UUID). */
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_-]{1,100}");

    public static File getCoverDir() {
        Context context = App.getContext();
        File dir = new File(context.getFilesDir(), COVER_DIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public static File getLocalCoverFile(String stationId) {
        return new File(getCoverDir(), coverFileName(stationId));
    }

    /**
     * Nombre del fichero de la carátula de una emisora. El identificador lo manda el servidor:
     * usado tal cual, uno como "../shared_prefs/…" escribía (y al cerrar sesión borraba) ficheros
     * de la aplicación fuera de esta carpeta. Los identificadores seguros conservan su nombre, así
     * que las carátulas ya guardadas siguen valiendo; el resto se sustituye por su SHA-256.
     */
    static String coverFileName(String stationId) {
        if (stationId != null && SAFE_NAME.matcher(stationId).matches()) return stationId;
        return "h_" + sha256Hex(stationId != null ? stationId : "");
    }

    private static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Copia [in] a [target] pasando por un temporal de la misma carpeta, con límite de tamaño:
     * una descarga cortada o demasiado grande no deja una carátula a medias.
     */
    private static void writeCover(InputStream in, File target) throws IOException {
        File tmp = new File(target.getParentFile(), target.getName() + ".part");
        long total = 0;
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = in.read(buffer)) != -1) {
                total += bytesRead;
                if (total > MAX_COVER_BYTES) throw new IOException("Carátula de más de " + MAX_COVER_BYTES + " bytes");
                out.write(buffer, 0, bytesRead);
            }
        } catch (IOException e) {
            tmp.delete();
            throw e;
        }
        if (!tmp.renameTo(target)) {
            tmp.delete();
            throw new IOException("No se pudo guardar la carátula");
        }
    }

    // Cache-bust Glide by the cover file's mtime so an edited cover (written to the same path)
    // is reloaded instead of served stale from cache. No-op for non-file uris (server covers).
    public static <T> RequestBuilder<T> applyLocalFileSignature(RequestBuilder<T> request, Uri uri) {
        if (uri != null && "file".equals(uri.getScheme()) && uri.getPath() != null) {
            return request.signature(new ObjectKey(new File(uri.getPath()).lastModified()));
        }
        return request;
    }

    public static void downloadCoverArt(String stationId, String coverArtUrl) {
        if (coverArtUrl == null || coverArtUrl.isEmpty()) return;

        executor.execute(() -> {
            try {
                File targetFile = getLocalCoverFile(stationId);
                String urlString = resolveCoverArtUrl(coverArtUrl);

                if (urlString == null) return;

                if (urlString.contains("/rest/getCoverArt")) {
                    downloadViaGlide(urlString, targetFile);
                } else {
                    downloadDirect(urlString, targetFile);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to download cover art for station " + stationId, e);
            }
        });
    }

    private static String resolveCoverArtUrl(String coverArtUrl) {
        if (coverArtUrl.startsWith("http://") || coverArtUrl.startsWith("https://")) {
            return coverArtUrl;
        }
        return io.github.jimenezgarciaca.nav4android.glide.CustomGlideRequest.createUrl(
                coverArtUrl, Preferences.getImageSize());
    }

    private static boolean downloadDirect(String urlString, File targetFile) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(urlString);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setInstanceFollowRedirects(true);

            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "HTTP " + responseCode + " downloading cover from " + StringUtil.redactCredentials(urlString));
                return false;
            }

            if (connection.getContentLengthLong() > MAX_COVER_BYTES) {
                Log.w(TAG, "Cover too large: " + StringUtil.redactCredentials(urlString));
                return false;
            }

            try (InputStream in = connection.getInputStream()) {
                writeCover(in, targetFile);
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to download cover from " + StringUtil.redactCredentials(urlString), e);
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static boolean downloadViaGlide(String urlString, File targetFile) {
        try {
            Context context = App.getContext();
            File cachedFile = Glide.with(context)
                    .asFile()
                    .load(urlString)
                    .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.DATA)
                    .submit()
                    .get();

            if (cachedFile != null && cachedFile.exists()) {
                try (InputStream in = new java.io.FileInputStream(cachedFile)) {
                    writeCover(in, targetFile);
                }
                return true;
            }
            return false;
        } catch (Exception e) {
            // La dirección lleva las credenciales del servidor: se tachan antes de registrarla.
            Log.e(TAG, "Failed to download cover via Glide from " + StringUtil.redactCredentials(urlString), e);
            return false;
        }
    }

    public static void deleteCoverArt(String stationId) {
        executor.execute(() -> {
            File file = getLocalCoverFile(stationId);
            if (file.exists()) {
                file.delete();
            }
        });
    }
}
