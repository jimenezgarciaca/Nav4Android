package io.github.jimenezgarciaca.nav4android.util;

import android.content.Context;
import android.net.Uri;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.documentfile.provider.DocumentFile;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.media3.common.util.UnstableApi;

import io.github.jimenezgarciaca.nav4android.App;
import io.github.jimenezgarciaca.nav4android.database.AppDatabase;
import io.github.jimenezgarciaca.nav4android.model.Download;
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;

import java.text.Normalizer;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ExternalAudioReader {
    private static final String TAG = "ExternalAudioReader";

    // Si la carpeta no se pudo leer, no se reintenta en cada consulta: los avisos de cambio hacen
    // que la interfaz vuelva a preguntar y eso sería un bucle.
    private static final long UNREADABLE_RETRY_MS = 30_000;

    /**
     * Lo que se sabe de la carpeta. Se sustituye entero al terminar cada reconstrucción, así nunca se
     * lee a medias; un borrado solo le quita entradas.
     */
    private static final class Index {
        final String dirUri;
        // Nombre normalizado → fichero cuyo tamaño coincide con el que se apuntó al escribirlo.
        final Map<String, DocumentFile> byKey;
        // Documento de cada fichero de la carpeta (verificado o no).
        final Set<String> present;
        // Documento → id de la canción cuya fila lo apunta.
        final Map<String, String> owners;
        // false si la carpeta no se pudo leer o el listado vino vacío (no se distingue de un fallo);
        // entonces se vuelve a intentar pasado un rato.
        final boolean reliable;
        final long builtAt = SystemClock.elapsedRealtime();

        Index(String dirUri, Map<String, DocumentFile> byKey, Set<String> present, Map<String, String> owners, boolean reliable) {
            this.dirUri = dirUri;
            this.byKey = byKey;
            this.present = present;
            this.owners = owners;
            this.reliable = reliable;
        }

        static Index unreadable(String dirUri) {
            return new Index(dirUri, new ConcurrentHashMap<>(), ConcurrentHashMap.newKeySet(), new ConcurrentHashMap<>(), false);
        }
    }

    private static final Object LOCK = new Object();
    // También ejecuta los borrados, así quedan en orden con las reconstrucciones.
    private static final ExecutorService REFRESH_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final MutableLiveData<Long> refreshEvents = new MutableLiveData<>();

    private static volatile Index index;
    private static volatile boolean refreshInProgress = false;
    private static volatile boolean refreshQueued = false;

    static String sanitizeFileName(String name) {
        String sanitized = name.replaceAll("[\\/:*?\\\"<>|]", "_");
        sanitized = sanitized.replaceAll("\\s+", " ").trim();
        return sanitized;
    }

    static String normalizeForComparison(String name) {
        String s = sanitizeFileName(name);
        s = Normalizer.normalize(s, Normalizer.Form.NFKD);
        s = s.replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        return s.toLowerCase(Locale.ROOT);
    }

    /** "artista - título (álbum)", el nombre (sin extensión) con el que el escritor guarda la canción. */
    static String baseName(Child media) {
        String artist = media.getArtist() != null ? media.getArtist() : "";
        String title = media.getTitle() != null ? media.getTitle() : (media.getId() != null ? media.getId() : "");
        String album = media.getAlbum() != null ? media.getAlbum() : "";
        String name = artist.isEmpty() ? title : artist + " - " + title;
        if (!album.isEmpty()) name += " (" + album + ")";
        return name;
    }

    /** El nombre cuando otra canción ya tiene el sencillo; los ficheros sin choque no cambian. */
    static String withId(String baseName, String id) {
        return baseName + " [" + id + "]";
    }

    private static String stripExtension(String fileName) {
        return fileName.replaceFirst("\\.[^\\.]+$", "");
    }

    // Por documento y no por la uri entera: la parte del árbol puede escribirse distinta.
    private static String docKey(Uri uri) {
        try {
            return uri.getAuthority() + "/" + DocumentsContract.getDocumentId(uri);
        } catch (RuntimeException e) {
            return uri.toString();
        }
    }

    /** True si la fila de otra canción apunta a ese fichero. Lee la tabla: fuera del hilo principal. */
    static boolean ownedByAnother(Uri fileUri, String songId) {
        return AppDatabase.getInstance().downloadDao().countOthersWithUri(fileUri.toString(), songId) > 0;
    }

    public static void ensureCache() {
        String uriString = Preferences.getDownloadDirectoryUri();
        if (uriString == null) {
            index = null;
            return;
        }

        Index current = index;
        if (current != null && uriString.equals(current.dirUri)
                && (current.reliable || SystemClock.elapsedRealtime() - current.builtAt < UNREADABLE_RETRY_MS)) {
            return;
        }

        synchronized (LOCK) {
            if (refreshInProgress) {
                return;
            }

            if (Looper.myLooper() == Looper.getMainLooper()) {
                scheduleRefreshLocked();
                return;
            }

            refreshInProgress = true;
        }

        try {
            rebuildCache();
        } finally {
            onRefreshFinished();
        }
    }

    public static void refreshCache() {
        refreshCacheAsync();
    }

    /** Vuelve a leer la carpeta. Mientras tanto se sigue usando el índice que había. */
    public static void refreshCacheAsync() {
        requestRefresh();
    }

    public static LiveData<Long> getRefreshEvents() {
        return refreshEvents;
    }

    /** El índice de la carpeta elegida ahora, o null si aún no está. */
    @Nullable
    private static Index currentIndex() {
        ensureCache();
        String uriString = Preferences.getDownloadDirectoryUri();
        Index current = index;
        return current != null && uriString != null && uriString.equals(current.dirUri) ? current : null;
    }

    public static Uri getUri(Child media) {
        Index current = currentIndex();
        if (current == null || media == null) return null;

        String base = baseName(media);
        DocumentFile file = current.byKey.get(normalizeForComparison(withId(base, media.getId())));
        if (file == null) {
            file = current.byKey.get(normalizeForComparison(base));
            // Mismo nombre que otra canción descargada: ese fichero es de ella.
            String owner = file != null ? current.owners.get(docKey(file.getUri())) : null;
            if (owner != null && !owner.equals(media.getId())) file = null;
        }
        return file != null && file.exists() ? file.getUri() : null;
    }

    /**
     * True solo si el índice de la carpeta actual está listo y fiable, la uri es de esa carpeta y el
     * fichero ya no está. Ante la duda, false: mejor intentar el fichero que dejar de usarlo sin red.
     */
    public static boolean isKnownMissing(Uri uri) {
        if (uri == null || !"content".equalsIgnoreCase(uri.getScheme())) return false;

        Index current = currentIndex();
        if (current == null || !current.reliable || !inFolder(uri, current.dirUri)) return false;

        return !current.present.contains(docKey(uri));
    }

    /** True si el fichero es de esa carpeta (y no de una elegida antes). */
    static boolean inFolder(Uri fileUri, String treeUri) {
        try {
            Uri tree = Uri.parse(treeUri);
            return Objects.equals(fileUri.getAuthority(), tree.getAuthority())
                    && DocumentsContract.getTreeDocumentId(tree).equals(DocumentsContract.getTreeDocumentId(fileUri));
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static void removeMetadata(Child media) {
        if (media == null) {
            return;
        }

        String base = baseName(media);
        String ownKey = normalizeForComparison(withId(base, media.getId()));
        ExternalDownloadMetadataStore.remove(ownKey);

        String plainKey = normalizeForComparison(base);
        Index current = index;
        DocumentFile plain = current != null ? current.byKey.get(plainKey) : null;
        String owner = plain != null ? current.owners.get(docKey(plain.getUri())) : null;
        // El nombre sencillo puede ser de otra canción con el mismo "artista - título (álbum)".
        if (owner == null || owner.equals(media.getId())) {
            ExternalDownloadMetadataStore.remove(plainKey);
            if (current != null) current.byKey.remove(plainKey);
        }
        if (current != null) current.byKey.remove(ownKey);
    }

    /**
     * Quita la descarga de la canción: el fichero y su fila, fuera del hilo principal. Funciona
     * aunque el índice se esté reconstruyendo, porque busca por la fila y, si no, en la carpeta.
     */
    public static void delete(Child media) {
        if (media == null || media.getId() == null) return;

        REFRESH_EXECUTOR.execute(() -> {
            try {
                deleteNow(media);
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not delete the download of " + media.getId(), e);
            }
            refreshEvents.postValue(SystemClock.elapsedRealtime());
        });
    }

    @OptIn(markerClass = UnstableApi.class)
    private static void deleteNow(Child media) {
        Context context = App.getContext();
        String id = media.getId();
        Download row = AppDatabase.getInstance().downloadDao().getOne(id);
        String rowUri = row != null ? row.getDownloadUri() : null;

        if (rowUri != null && !rowUri.isEmpty() && !rowUri.startsWith("content:")) {
            // Descarga interna de antes de elegir la carpeta: la quita el gestor de descargas.
            DownloadUtil.getDownloadTracker(context).remove(id);
            return;
        }

        DocumentFile file = null;
        if (rowUri != null && !rowUri.isEmpty()) {
            DocumentFile candidate = DocumentFile.fromSingleUri(context, Uri.parse(rowUri));
            if (candidate != null && candidate.exists()) {
                // Otra fila apunta al mismo fichero (choque de versiones anteriores): es de las dos,
                // así que solo se quita la fila de esta.
                if (ownedByAnother(candidate.getUri(), id)) {
                    new DownloadRepository().delete(id);
                    return;
                }
                file = candidate;
            }
        }
        if (file == null) file = findInFolder(context, media);

        if (file != null) {
            String name = file.getName();
            Uri fileUri = file.getUri();
            // Si no se pudo borrar, la fila se queda: la canción sigue estando en el móvil.
            if (!file.delete()) return;
            if (name != null) ExternalDownloadMetadataStore.remove(normalizeForComparison(stripExtension(name)));
            forget(fileUri);
        }

        // Sin la fila la canción sale de Descargas y no se sigue prefiriendo una uri que ya no existe.
        new DownloadRepository().delete(id);
    }

    /** Busca el fichero de la canción por nombre, sin fiarse del índice. */
    @Nullable
    private static DocumentFile findInFolder(Context context, Child media) {
        String uriString = Preferences.getDownloadDirectoryUri();
        if (uriString == null) return null;
        DocumentFile directory = DocumentFile.fromTreeUri(context, Uri.parse(uriString));
        if (directory == null || !directory.canRead()) return null;

        String base = baseName(media);
        String ownKey = normalizeForComparison(withId(base, media.getId()));
        String plainKey = normalizeForComparison(base);
        DocumentFile plain = null;
        for (DocumentFile file : directory.listFiles()) {
            if (file == null || file.isDirectory()) continue;
            String name = file.getName();
            if (name == null) continue;
            String key = normalizeForComparison(stripExtension(name));
            if (key.equals(ownKey)) return file;
            if (plain == null && key.equals(plainKey)) plain = file;
        }
        if (plain != null && ownedByAnother(plain.getUri(), media.getId())) return null;
        return plain;
    }

    /** Saca un fichero borrado del índice actual sin esperar a releer la carpeta. */
    private static void forget(Uri fileUri) {
        Index current = index;
        if (current == null) return;
        String doc = docKey(fileUri);
        current.present.remove(doc);
        current.owners.remove(doc);
        current.byKey.values().removeIf(file -> docKey(file.getUri()).equals(doc));
    }

    private static void requestRefresh() {
        synchronized (LOCK) {
            scheduleRefreshLocked();
        }
    }

    private static void scheduleRefreshLocked() {
        if (refreshInProgress) {
            refreshQueued = true;
            return;
        }

        refreshInProgress = true;
        REFRESH_EXECUTOR.execute(() -> {
            try {
                rebuildCache();
            } finally {
                onRefreshFinished();
            }
        });
    }

    /**
     * Relee la carpeta. No toca el almacén de tamaños: una lectura a medias (o un fichero que se
     * está escribiendo) borraba tamaños buenos y la canción dejaba de contar como descargada.
     */
    private static void rebuildCache() {
        String uriString = Preferences.getDownloadDirectoryUri();
        if (uriString == null) {
            index = null;
            return;
        }

        Index previous = index;
        boolean sameFolder = previous != null && uriString.equals(previous.dirUri);

        DocumentFile directory = DocumentFile.fromTreeUri(App.getContext(), Uri.parse(uriString));
        if (directory == null || !directory.canRead()) {
            // Se conserva lo que había de esta carpeta; si no había nada, se marca para reintentar.
            if (!sameFolder) index = Index.unreadable(uriString);
            return;
        }

        DocumentFile[] files = directory.listFiles();
        // listFiles() devuelve vacío también si la consulta falla: con un índice lleno no se fía.
        if (files.length == 0 && sameFolder && !previous.present.isEmpty()) {
            return;
        }

        Map<String, Long> expectedSizes = ExternalDownloadMetadataStore.snapshot();
        Map<String, DocumentFile> byKey = new ConcurrentHashMap<>();
        Set<String> present = ConcurrentHashMap.newKeySet();

        for (DocumentFile file : files) {
            if (file == null || file.isDirectory()) continue;
            String existing = file.getName();
            if (existing == null) continue;

            present.add(docKey(file.getUri()));
            String key = normalizeForComparison(stripExtension(existing));
            Long expected = expectedSizes.get(key);
            if (expected != null && expected > 0 && file.length() == expected) {
                byKey.put(key, file);
            }
        }

        index = new Index(uriString, byKey, present, loadOwners(), files.length > 0);
    }

    private static Map<String, String> loadOwners() {
        Map<String, String> owners = new ConcurrentHashMap<>();
        List<Download> rows;
        try {
            rows = AppDatabase.getInstance().downloadDao().getAllSync();
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not read the download table", e);
            rows = Collections.emptyList();
        }
        for (Download row : rows) {
            String uri = row.getDownloadUri();
            if (uri == null || !uri.startsWith("content:") || row.getId() == null) continue;
            owners.put(docKey(Uri.parse(uri)), row.getId());
        }
        return owners;
    }

    private static void onRefreshFinished() {
        boolean runAgain;
        synchronized (LOCK) {
            refreshInProgress = false;
            runAgain = refreshQueued;
            refreshQueued = false;
        }

        refreshEvents.postValue(SystemClock.elapsedRealtime());

        if (runAgain) {
            requestRefresh();
        }
    }
}
