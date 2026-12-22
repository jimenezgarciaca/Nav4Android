package io.github.jimenezgarciaca.nav4android.crash

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.util.Log
import io.github.jimenezgarciaca.nav4android.BuildConfig
import io.github.jimenezgarciaca.nav4android.subsonic.utils.StringUtil
import java.io.File
import kotlin.system.exitProcess

/**
 * Manejador propio de cierres (R4b, en lugar de customactivityoncrash): guarda el informe del último
 * cierre y abre CrashActivity en su propio proceso para mostrarlo y compartirlo.
 *
 * El informe lleva la versión de la app, la de Android y el modelo, sin identificadores del
 * dispositivo, y se tachan las credenciales que pueda haber en un mensaje (direcciones con u, t y s).
 * Si la app se vuelve a cerrar en menos de tres segundos, no se abre la pantalla (evita un bucle).
 */
object CrashHandler {
    private const val TAG = "CrashHandler"
    private const val FILE = "last_crash.txt"
    private const val MIN_INTERVAL_MS = 3000L

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val file = reportFile(appContext)
                val tooSoon = file.exists() && System.currentTimeMillis() - file.lastModified() < MIN_INTERVAL_MS
                file.parentFile?.mkdirs()
                file.writeText(buildReport(error))
                if (!tooSoon) {
                    appContext.startActivity(Intent(appContext, CrashActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    Process.killProcess(Process.myPid())
                    exitProcess(10)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "No se pudo guardar el informe del cierre", t)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun reportFile(context: Context): File = File(context.filesDir, "crash/$FILE")

    fun readReport(context: Context): String? =
        reportFile(context).takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }

    private fun buildReport(error: Throwable): String {
        val header = buildString {
            appendLine("Nav4Android ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Modelo: ${Build.MODEL}")
        }
        // Las pilas muy largas (un bucle de llamadas) se recortan: con el principio basta.
        val stack = Log.getStackTraceString(error).lineSequence().take(400).joinToString("\n")
        return StringUtil.redactCredentials("$header\n$stack") ?: header
    }
}
