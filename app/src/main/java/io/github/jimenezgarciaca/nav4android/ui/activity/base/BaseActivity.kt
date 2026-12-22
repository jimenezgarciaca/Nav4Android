package io.github.jimenezgarciaca.nav4android.ui.activity.base

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.jimenezgarciaca.nav4android.helper.ThemeHelper
import io.github.jimenezgarciaca.nav4android.service.DownloaderService
import io.github.jimenezgarciaca.nav4android.service.MediaService
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil
import io.github.jimenezgarciaca.nav4android.util.LocalNetworkUtil
import io.github.jimenezgarciaca.nav4android.util.Preferences

/** Lo común de la actividad: descargas, conexión con el reproductor, permisos y aviso de batería. */
@UnstableApi
open class BaseActivity : AppCompatActivity() {
    private var localNetworkRequestOpen = false
    private var downloadListenerRegistered = false

    lateinit var mediaBrowserListenableFuture: ListenableFuture<MediaBrowser>
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.enableThemeSwitch(this)
        super.onCreate(savedInstanceState)
        initializeDownloader()
        checkBatteryOptimization()
        checkPermission()
    }

    override fun onStart() {
        // Lo que se pone en marcha dentro de super.onStart() puede pedir el reproductor: tiene que existir antes.
        mediaBrowserListenableFuture = MediaBrowser.Builder(this, SessionToken(this, ComponentName(this, MediaService::class.java))).buildAsync()
        super.onStart()
        ThemeHelper.setNavigationBarColor(this)
    }

    override fun onResume() {
        super.onResume()
        if (shouldAskNotificationPermission()) {
            DownloadUtil.getDownloadManager(this).addListener(downloadListener)
            downloadListenerRegistered = true
        }
    }

    override fun onPause() {
        unregisterDownloadListener()
        super.onPause()
    }

    override fun onStop() {
        MediaBrowser.releaseFuture(mediaBrowserListenableFuture)
        super.onStop()
    }

    private fun unregisterDownloadListener() {
        if (!downloadListenerRegistered) return
        downloadListenerRegistered = false
        DownloadUtil.getDownloadManager(this).removeListener(downloadListener)
    }

    private fun checkBatteryOptimization() {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        if (!power.isIgnoringBatteryOptimizations(packageName) && Preferences.askForOptimization()) {
            // Se muestra una sola vez; después se puede cambiar desde los ajustes del sistema.
            Preferences.dontAskForOptimization()
            showBatteryOptimizationDialog()
        }
    }

    /** La actividad lo dibuja a su manera (diálogo en Compose). */
    protected open fun showBatteryOptimizationDialog() {}

    private fun checkPermission() {
        // Al arrancar solo se pide el permiso de red local (Android 17+), y solo si el servidor está
        // en la red local. El de notificaciones se pide al empezar la primera descarga.
        if (LocalNetworkUtil.needsPermission(this, Preferences.getServer())) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_LOCAL_NETWORK), 101)
            // Después de la llamada: al recrearse, la petición repetida se rechaza dentro de ella mientras la primera sigue abierta.
            localNetworkRequestOpen = true
        }
    }

    private val downloadListener = object : DownloadManager.Listener {
        override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
            if (download.state == Download.STATE_QUEUED || download.state == Download.STATE_DOWNLOADING) {
                runOnUiThread(::askNotificationPermission)
            }
        }
    }

    private fun shouldAskNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !Preferences.wasNotificationPermissionAsked() &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    // Una sola vez por instalación, para avisar del progreso y del final de las descargas.
    private fun askNotificationPermission() {
        if (!shouldAskNotificationPermission() || localNetworkRequestOpen) return
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        Preferences.setNotificationPermissionAsked()
        unregisterDownloadListener()
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101) localNetworkRequestOpen = false
    }

    protected fun isLocalNetworkRequestOpen(): Boolean = localNetworkRequestOpen

    private fun initializeDownloader() {
        try {
            DownloadService.start(this, DownloaderService::class.java)
        } catch (e: IllegalStateException) {
            DownloadService.startForeground(this, DownloaderService::class.java)
        }
    }
}
