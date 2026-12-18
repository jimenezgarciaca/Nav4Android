package io.github.jimenezgarciaca.nav4android.util

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Registro de los hitos del arranque (aplicación, servicio y conexiones de Android Auto)
 * con los milisegundos transcurridos desde que arrancó el proceso.
 *
 * Sirve para comprobar si Android Auto llega a conectar con el servicio y cuánto tarda en
 * obtener respuesta. Las líneas van a logcat (etiqueta [TAG]) y a un fichero propio que se
 * puede consultar y compartir desde Ajustes, sin necesidad de adb.
 */
object StartupTrace {
    private const val TAG = "Nav4Startup"
    private const val FILE_NAME = "startup_trace.txt"
    private const val MAX_LINES = 400

    private val writer = Executors.newSingleThreadExecutor()
    @Volatile private var file: File? = null

    /** Llamar al inicio de Application.onCreate; marca el comienzo de un arranque nuevo. */
    @JvmStatic
    fun init(context: Context) {
        file = File(context.filesDir, FILE_NAME)
        append("---- arranque del proceso ${Process.myPid()} ----")
    }

    @JvmStatic
    fun mark(event: String) {
        val sinceStart = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
        val line = "${clock()} +${sinceStart} ms  $event"
        Log.i(TAG, line)
        append(line)
    }

    /** Contenido del registro, de lo más antiguo a lo más reciente. */
    @JvmStatic
    fun read(context: Context): String {
        val f = File(context.filesDir, FILE_NAME)
        return try {
            if (f.exists()) f.readText() else ""
        } catch (e: Exception) {
            ""
        }
    }

    @JvmStatic
    fun clear(context: Context) {
        val f = File(context.filesDir, FILE_NAME)
        writer.execute {
            try {
                f.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun append(line: String) {
        val target = file ?: return
        writer.execute {
            try {
                target.appendText(line + "\n")
                trim(target)
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo escribir el registro de arranque", e)
            }
        }
    }

    private fun trim(target: File) {
        if (target.length() < MAX_LINES * 60L) return
        val lines = target.readLines()
        if (lines.size > MAX_LINES) {
            target.writeText(lines.takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
        }
    }

    private fun clock(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date())
}
