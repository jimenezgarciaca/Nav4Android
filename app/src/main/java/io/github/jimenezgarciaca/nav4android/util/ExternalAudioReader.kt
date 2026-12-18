package io.github.jimenezgarciaca.nav4android.util

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.util.Log
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.database.AppDatabase
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.repository.DownloadRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

object ExternalAudioReader {
    private const val TAG = "ExternalAudioReader"

    // Si la carpeta no se pudo leer, no se reintenta en cada consulta: los avisos de cambio hacen
    // que la interfaz vuelva a preguntar y eso sería un bucle.
    private const val UNREADABLE_RETRY_MS = 30_000L

    private val INVALID_CHARS = Regex("""[\/:*?\"<>|]""")
    private val WHITESPACE = Regex("""\s+""")
    private val DIACRITICS = Regex("""\p{InCombiningDiacriticalMarks}+""")
    private val EXTENSION = Regex("""\.[^.]+$""")

    /**
     * Lo que se sabe de la carpeta. Se sustituye entero al terminar cada reconstrucción, así nunca se
     * lee a medias; un borrado solo le quita entradas.
     */
    private class Index(
        val dirUri: String,
        // Nombre normalizado → fichero cuyo tamaño coincide con el que se apuntó al escribirlo.
        val byKey: MutableMap<String, DocumentFile>,
        // Documento de cada fichero de la carpeta (verificado o no).
        val present: MutableSet<String>,
        // Documento → id de la canción cuya fila lo apunta.
        val owners: MutableMap<String, String>,
        // false si la carpeta no se pudo leer o el listado vino vacío (no se distingue de un fallo);
        // entonces se vuelve a intentar pasado un rato.
        val reliable: Boolean,
    ) {
        val builtAt: Long = SystemClock.elapsedRealtime()

        companion object {
            fun unreadable(dirUri: String) = Index(
                dirUri,
                ConcurrentHashMap(),
                ConcurrentHashMap.newKeySet(),
                ConcurrentHashMap(),
                false,
            )
        }
    }

    private val LOCK = Any()

    // También ejecuta los borrados, así quedan en orden con las reconstrucciones.
    private val REFRESH_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor()
    private val refreshEvents = MutableLiveData<Long>()

    @Volatile
    private var index: Index? = null

    @Volatile
    private var refreshInProgress = false

    @Volatile
    private var refreshQueued = false

    @VisibleForTesting
    @JvmStatic
    fun sanitizeFileName(name: String): String =
        name.replace(INVALID_CHARS, "_").replace(WHITESPACE, " ").trim()

    @VisibleForTesting
    @JvmStatic
    fun normalizeForComparison(name: String): String {
        var s = sanitizeFileName(name)
        s = Normalizer.normalize(s, Normalizer.Form.NFKD)
        s = s.replace(DIACRITICS, "")
        return s.lowercase(Locale.ROOT)
    }

    /** "artista - título (álbum)", el nombre (sin extensión) con el que el escritor guarda la canción. */
    @VisibleForTesting
    @JvmStatic
    fun baseName(media: Child): String {
        val artist = media.artist ?: ""
        val title = media.title ?: media.id
        val album = media.album ?: ""
        var name = if (artist.isEmpty()) title else "$artist - $title"
        if (album.isNotEmpty()) name += " ($album)"
        return name
    }

    /** El nombre cuando otra canción ya tiene el sencillo; los ficheros sin choque no cambian. */
    @VisibleForTesting
    @JvmStatic
    fun withId(baseName: String, id: String?): String = "$baseName [$id]"

    private fun stripExtension(fileName: String): String = fileName.replaceFirst(EXTENSION, "")

    // Por documento y no por la uri entera: la parte del árbol puede escribirse distinta.
    private fun docKey(uri: Uri): String = try {
        uri.authority + "/" + DocumentsContract.getDocumentId(uri)
    } catch (e: RuntimeException) {
        uri.toString()
    }

    /** True si la fila de otra canción apunta a ese fichero. Lee la tabla: fuera del hilo principal. */
    @JvmStatic
    fun ownedByAnother(fileUri: Uri, songId: String?): Boolean =
        AppDatabase.getInstance().downloadDao().countOthersWithUri(fileUri.toString(), songId) > 0

    @JvmStatic
    fun ensureCache() {
        val uriString = Preferences.getDownloadDirectoryUri()
        if (uriString == null) {
            index = null
            return
        }

        val current = index
        if (current != null && uriString == current.dirUri &&
            (current.reliable || SystemClock.elapsedRealtime() - current.builtAt < UNREADABLE_RETRY_MS)
        ) {
            return
        }

        synchronized(LOCK) {
            if (refreshInProgress) return
            if (Looper.myLooper() == Looper.getMainLooper()) {
                scheduleRefreshLocked()
                return
            }
            refreshInProgress = true
        }

        try {
            rebuildCache()
        } finally {
            onRefreshFinished()
        }
    }

    @JvmStatic
    fun refreshCache() {
        refreshCacheAsync()
    }

    /** Vuelve a leer la carpeta. Mientras tanto se sigue usando el índice que había. */
    @JvmStatic
    fun refreshCacheAsync() {
        requestRefresh()
    }

    @JvmStatic
    fun getRefreshEvents(): LiveData<Long> = refreshEvents

    /** El índice de la carpeta elegida ahora, o null si aún no está. */
    private fun currentIndex(): Index? {
        ensureCache()
        val uriString = Preferences.getDownloadDirectoryUri()
        val current = index
        return if (current != null && uriString != null && uriString == current.dirUri) current else null
    }

    @JvmStatic
    fun getUri(media: Child?): Uri? {
        val current = currentIndex()
        if (current == null || media == null) return null

        val base = baseName(media)
        var file = current.byKey[normalizeForComparison(withId(base, media.id))]
        if (file == null) {
            file = current.byKey[normalizeForComparison(base)]
            // Mismo nombre que otra canción descargada: ese fichero es de ella.
            val owner = if (file != null) current.owners[docKey(file.uri)] else null
            if (owner != null && owner != media.id) file = null
        }
        return if (file != null && file.exists()) file.uri else null
    }

    /**
     * True solo si el índice de la carpeta actual está listo y fiable, la uri es de esa carpeta y el
     * fichero ya no está. Ante la duda, false: mejor intentar el fichero que dejar de usarlo sin red.
     */
    @JvmStatic
    fun isKnownMissing(uri: Uri?): Boolean {
        if (uri == null || !"content".equals(uri.scheme, ignoreCase = true)) return false

        val current = currentIndex()
        if (current == null || !current.reliable || !inFolder(uri, current.dirUri)) return false

        return !current.present.contains(docKey(uri))
    }

    /** True si el fichero es de esa carpeta (y no de una elegida antes). */
    @JvmStatic
    fun inFolder(fileUri: Uri, treeUri: String): Boolean = try {
        val tree = Uri.parse(treeUri)
        fileUri.authority == tree.authority &&
            DocumentsContract.getTreeDocumentId(tree) == DocumentsContract.getTreeDocumentId(fileUri)
    } catch (e: RuntimeException) {
        false
    }

    @JvmStatic
    fun removeMetadata(media: Child?) {
        if (media == null) return

        val base = baseName(media)
        val ownKey = normalizeForComparison(withId(base, media.id))
        ExternalDownloadMetadataStore.remove(ownKey)

        val plainKey = normalizeForComparison(base)
        val current = index
        val plain = current?.byKey?.get(plainKey)
        val owner = if (plain != null) current.owners[docKey(plain.uri)] else null
        // El nombre sencillo puede ser de otra canción con el mismo "artista - título (álbum)".
        if (owner == null || owner == media.id) {
            ExternalDownloadMetadataStore.remove(plainKey)
            current?.byKey?.remove(plainKey)
        }
        current?.byKey?.remove(ownKey)
    }

    /**
     * Quita la descarga de la canción: el fichero y su fila, fuera del hilo principal. Funciona
     * aunque el índice se esté reconstruyendo, porque busca por la fila y, si no, en la carpeta.
     */
    @JvmStatic
    fun delete(media: Child?) {
        if (media == null) return

        REFRESH_EXECUTOR.execute {
            try {
                deleteNow(media)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not delete the download of ${media.id}", e)
            }
            refreshEvents.postValue(SystemClock.elapsedRealtime())
        }
    }

    @OptIn(markerClass = [UnstableApi::class])
    private fun deleteNow(media: Child) {
        val context = App.getContext()
        val id = media.id
        val row: Download? = AppDatabase.getInstance().downloadDao().getOne(id)
        val rowUri = row?.downloadUri

        if (!rowUri.isNullOrEmpty() && !rowUri.startsWith("content:")) {
            // Descarga interna de antes de elegir la carpeta: la quita el gestor de descargas.
            DownloadUtil.getDownloadTracker(context).remove(id)
            return
        }

        var file: DocumentFile? = null
        if (!rowUri.isNullOrEmpty()) {
            val candidate = DocumentFile.fromSingleUri(context, Uri.parse(rowUri))
            if (candidate != null && candidate.exists()) {
                // Otra fila apunta al mismo fichero (choque de versiones anteriores): es de las dos,
                // así que solo se quita la fila de esta.
                if (ownedByAnother(candidate.uri, id)) {
                    DownloadRepository().delete(id)
                    return
                }
                file = candidate
            }
        }
        if (file == null) file = findInFolder(context, media)

        if (file != null) {
            val name = file.name
            val fileUri = file.uri
            // Si no se pudo borrar, la fila se queda: la canción sigue estando en el móvil.
            if (!file.delete()) return
            if (name != null) ExternalDownloadMetadataStore.remove(normalizeForComparison(stripExtension(name)))
            forget(fileUri)
        }

        // Sin la fila la canción sale de Descargas y no se sigue prefiriendo una uri que ya no existe.
        DownloadRepository().delete(id)
    }

    /** Busca el fichero de la canción por nombre, sin fiarse del índice. */
    private fun findInFolder(context: Context, media: Child): DocumentFile? {
        val uriString = Preferences.getDownloadDirectoryUri() ?: return null
        val directory = DocumentFile.fromTreeUri(context, Uri.parse(uriString))
        if (directory == null || !directory.canRead()) return null

        val base = baseName(media)
        val ownKey = normalizeForComparison(withId(base, media.id))
        val plainKey = normalizeForComparison(base)
        var plain: DocumentFile? = null
        for (file in directory.listFiles()) {
            if (file == null || file.isDirectory) continue
            val name = file.name ?: continue
            val key = normalizeForComparison(stripExtension(name))
            if (key == ownKey) return file
            if (plain == null && key == plainKey) plain = file
        }
        if (plain != null && ownedByAnother(plain.uri, media.id)) return null
        return plain
    }

    /** Saca un fichero borrado del índice actual sin esperar a releer la carpeta. */
    private fun forget(fileUri: Uri) {
        val current = index ?: return
        val doc = docKey(fileUri)
        current.present.remove(doc)
        current.owners.remove(doc)
        current.byKey.values.removeIf { docKey(it.uri) == doc }
    }

    private fun requestRefresh() {
        synchronized(LOCK) {
            scheduleRefreshLocked()
        }
    }

    private fun scheduleRefreshLocked() {
        if (refreshInProgress) {
            refreshQueued = true
            return
        }
        refreshInProgress = true
        REFRESH_EXECUTOR.execute {
            try {
                rebuildCache()
            } finally {
                onRefreshFinished()
            }
        }
    }

    /**
     * Relee la carpeta. No toca el almacén de tamaños: una lectura a medias (o un fichero que se
     * está escribiendo) borraba tamaños buenos y la canción dejaba de contar como descargada.
     */
    private fun rebuildCache() {
        val uriString = Preferences.getDownloadDirectoryUri()
        if (uriString == null) {
            index = null
            return
        }

        val previous = index
        val sameFolder = previous != null && uriString == previous.dirUri

        val directory = DocumentFile.fromTreeUri(App.getContext(), Uri.parse(uriString))
        if (directory == null || !directory.canRead()) {
            // Se conserva lo que había de esta carpeta; si no había nada, se marca para reintentar.
            if (!sameFolder) index = Index.unreadable(uriString)
            return
        }

        val files = directory.listFiles()
        // listFiles() devuelve vacío también si la consulta falla: con un índice lleno no se fía.
        if (files.isEmpty() && sameFolder && previous!!.present.isNotEmpty()) return

        val expectedSizes = ExternalDownloadMetadataStore.snapshot()
        val byKey: MutableMap<String, DocumentFile> = ConcurrentHashMap()
        val present: MutableSet<String> = ConcurrentHashMap.newKeySet()

        for (file in files) {
            if (file == null || file.isDirectory) continue
            val existing = file.name ?: continue

            present.add(docKey(file.uri))
            val key = normalizeForComparison(stripExtension(existing))
            val expected = expectedSizes[key]
            if (expected != null && expected > 0 && file.length() == expected) {
                byKey[key] = file
            }
        }

        index = Index(uriString, byKey, present, loadOwners(), files.isNotEmpty())
    }

    private fun loadOwners(): MutableMap<String, String> {
        val owners: MutableMap<String, String> = ConcurrentHashMap()
        val rows: List<Download> = try {
            AppDatabase.getInstance().downloadDao().getAllSync()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not read the download table", e)
            emptyList()
        }
        for (row in rows) {
            val uri = row.downloadUri
            if (uri == null || !uri.startsWith("content:")) continue
            owners[docKey(Uri.parse(uri))] = row.id
        }
        return owners
    }

    private fun onRefreshFinished() {
        val runAgain: Boolean
        synchronized(LOCK) {
            refreshInProgress = false
            runAgain = refreshQueued
            refreshQueued = false
        }

        refreshEvents.postValue(SystemClock.elapsedRealtime())

        if (runAgain) requestRefresh()
    }
}
