package io.github.jimenezgarciaca.nav4android.provider;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.UriMatcher;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.FutureTarget;
import com.bumptech.glide.signature.ObjectKey;
import io.github.jimenezgarciaca.nav4android.App;
import io.github.jimenezgarciaca.nav4android.util.MusicUtil;
import io.github.jimenezgarciaca.nav4android.BuildConfig;
import io.github.jimenezgarciaca.nav4android.glide.CustomGlideRequest;
import io.github.jimenezgarciaca.nav4android.util.Preferences;
import io.github.jimenezgarciaca.nav4android.util.RadioCoverArtDownloader;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public class AlbumArtContentProvider extends ContentProvider {
    public static final String AUTHORITY = BuildConfig.APPLICATION_ID + ".albumart.provider";
    public static final String ALBUM_ART = "albumArt";
    private static final int LOAD_TIMEOUT_S = 30;
    private ExecutorService executor;

    private static final UriMatcher uriMatcher = new UriMatcher(UriMatcher.NO_MATCH);

    static {
        uriMatcher.addURI(AUTHORITY, "albumArt/*", 1);
    }

    /** Tamaño de la firma de los identificadores "ir_" (bytes de HMAC-SHA256 que se conservan). */
    private static final int SIGNATURE_BYTES = 16;
    private static final String SIGNATURE_KEY_PREF = "artwork_link_key";

    /**
     * Identificador "ir_" para la carátula de una emisora que está en una URL externa. Va firmado
     * con una clave de esta instalación: el proveedor está exportado y, sin firma, cualquier app
     * podía pedirle que descargara la dirección que quisiera (también de la red local, sin el
     * permiso que exige Android 17) y leer la respuesta.
     */
    public static String radioArtworkId(String url) {
        String encodedUrl = Base64.encodeToString(url.getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return "ir_" + encodedUrl + "." + sign(encodedUrl);
    }

    private static String sign(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signatureKey(), "HmacSHA256"));
            byte[] full = mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(Arrays.copyOf(full, SIGNATURE_BYTES),
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static synchronized byte[] signatureKey() {
        SharedPreferences prefs = App.getInstance().getPreferences();
        String stored = prefs.getString(SIGNATURE_KEY_PREF, null);
        if (stored != null) return Base64.decode(stored, Base64.NO_WRAP);
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        prefs.edit().putString(SIGNATURE_KEY_PREF, Base64.encodeToString(key, Base64.NO_WRAP)).apply();
        return key;
    }

    /** La URL de un identificador "ir_" con firma válida, o null. */
    @Nullable
    private static String verifiedRadioUrl(String signedId) {
        int dot = signedId.lastIndexOf('.');
        if (dot <= 0) return null;
        String encodedUrl = signedId.substring(0, dot);
        String signature = signedId.substring(dot + 1);
        if (!MessageDigest.isEqual(sign(encodedUrl).getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        try {
            return new String(Base64.decode(encodedUrl, Base64.URL_SAFE), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static Uri contentUri(String artworkId) {
        return new Uri.Builder()
                .scheme(ContentResolver.SCHEME_CONTENT)
                .authority(AUTHORITY)
                .appendPath(ALBUM_ART)
                .appendPath(artworkId)
                .build();
    }

    @Nullable
    @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode) throws FileNotFoundException {
        Context context = getContext();
        String albumId = uri.getLastPathSegment();
        Uri artworkUri = null;
        File localFile = null;
        String signature = null;

        // El proveedor está exportado (lo leen Android Auto y la interfaz del sistema), así que el
        // identificador no es de fiar: getLastPathSegment decodifica %2F, y sin estas comprobaciones
        // otra aplicación podía leer cualquier fichero privado ("rl_..%2Fshared_prefs%2F...") o
        // hacer que esta descargara direcciones arbitrarias ("ir_" con cualquier URL).
        if (albumId == null || albumId.isEmpty() || albumId.contains("/") || albumId.contains("..")) {
            throw new FileNotFoundException("Identificador de carátula no válido");
        }

        if (albumId.startsWith("rl_")) {
            // Local radio cover: stored in our app-private files dir, which other processes
            // (SystemUI media controls, Android Auto) cannot open directly. Reading it here in the
            // provider's own process and piping the bytes makes it accessible cross-process.
            localFile = RadioCoverArtDownloader.getLocalCoverFile(albumId.substring("rl_".length()));
            if (!isInside(localFile, RadioCoverArtDownloader.getCoverDir())) {
                throw new FileNotFoundException("Carátula fuera de su carpeta");
            }
        } else if (albumId.startsWith("ir_")) {
            String decodedUrl = verifiedRadioUrl(albumId.substring("ir_".length()));
            if (decodedUrl == null) {
                throw new FileNotFoundException("Carátula no válida");
            }
            artworkUri = Uri.parse(decodedUrl);
            String scheme = artworkUri.getScheme();
            if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    || !MusicUtil.isImageUrl(decodedUrl)) {
                throw new FileNotFoundException("Carátula no válida");
            }
        } else {
            artworkUri = Uri.parse(CustomGlideRequest.createUrl(albumId, Preferences.getImageSize()));
            // La misma firma que les pone la interfaz (CustomGlideRequest.createRequestOptions):
            // así las dos comparten la entrada de la caché en vez de guardar cada carátula dos veces.
            signature = albumId;
        }

        final File localFileFinal = localFile;
        final Uri artworkUriFinal = artworkUri;
        final String signatureFinal = signature;

        try {
            // use pipe to communicate between background thread and caller of openFile()
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            ParcelFileDescriptor readSide = pipe[0];
            ParcelFileDescriptor writeSide = pipe[1];

            // perform loading in background thread to avoid blocking UI
            executor.execute(() -> {
                try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(writeSide)) {

                    // local radio cover: read directly from disk; otherwise fetch via Glide
                    File file;
                    if (localFileFinal != null) {
                        file = localFileFinal;
                    } else {
                        var fileRequest = Glide.with(context)
                                .asFile()
                                .load(artworkUriFinal)
                                .diskCacheStrategy(DiskCacheStrategy.DATA);
                        if (signatureFinal != null) {
                            fileRequest = fileRequest.signature(new ObjectKey(signatureFinal));
                        }
                        if (Preferences.isDataSavingMode()) {
                            fileRequest = fileRequest.onlyRetrieveFromCache(true);
                        }
                        // Con límite: sin él, una descarga atascada dejaba ocupado para siempre
                        // uno de los pocos hilos del proveedor.
                        FutureTarget<File> future = fileRequest.submit();
                        try {
                            file = future.get(LOAD_TIMEOUT_S, TimeUnit.SECONDS);
                        } catch (TimeoutException e) {
                            future.cancel(true);
                            throw e;
                        }
                    }

                    // copy artwork down pipe returned by ContentProvider
                    try (InputStream in = new FileInputStream(file)) {
                        byte[] buffer = new byte[8192];
                        int bytesRead;
                        while ((bytesRead = in.read(buffer)) != -1) {
                            out.write(buffer, 0, bytesRead);
                        }
                    } catch (Exception e) {
                        writeSide.closeWithError("Failed to load image: " + e.getMessage());
                    }

                } catch (Exception e) {
                    try {
                        writeSide.closeWithError("Failed to load image: " + e.getMessage());
                    } catch (IOException ignored) {}
                }
            });

            return readSide;

        } catch (IOException e) {
            throw new FileNotFoundException("Could not create pipe: " + e.getMessage());
        }
    }

    private static boolean isInside(File file, File dir) {
        try {
            String dirPath = dir.getCanonicalPath() + File.separator;
            return file.getCanonicalPath().startsWith(dirPath);
        } catch (java.io.IOException e) {
            return false;
        }
    }

    @Override
    public boolean onCreate() {
        executor = Executors.newFixedThreadPool(
                Math.max(2, Runtime.getRuntime().availableProcessors() / 2)
        );
        return true;
    }

    @Override
    public void shutdown() {
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
            }
        }
    }

    @Nullable
    @Override
    public Cursor query(@NonNull Uri uri, @Nullable String[] strings, @Nullable String s, @Nullable String[] strings1, @Nullable String s1) {
        return null;
    }

    @Nullable
    @Override
    public String getType(@NonNull Uri uri) {
        return "";
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues contentValues) {
        return null;
    }

    @Override
    public int delete(@NonNull Uri uri, @Nullable String s, @Nullable String[] strings) {
        return 0;
    }

    @Override
    public int update(@NonNull Uri uri, @Nullable ContentValues contentValues, @Nullable String s, @Nullable String[] strings) {
        return 0;
    }
}
