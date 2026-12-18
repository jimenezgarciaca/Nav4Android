package io.github.jimenezgarciaca.nav4android.ui.activity.base;

import android.Manifest;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.offline.Download;
import androidx.media3.exoplayer.offline.DownloadManager;
import androidx.media3.exoplayer.offline.DownloadService;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionToken;

import io.github.jimenezgarciaca.nav4android.helper.ThemeHelper;
import io.github.jimenezgarciaca.nav4android.service.DownloaderService;
import io.github.jimenezgarciaca.nav4android.service.MediaService;
import io.github.jimenezgarciaca.nav4android.ui.dialog.BatteryOptimizationDialog;
import io.github.jimenezgarciaca.nav4android.util.DownloadUtil;
import io.github.jimenezgarciaca.nav4android.util.LocalNetworkUtil;
import io.github.jimenezgarciaca.nav4android.util.Preferences;
import com.google.common.util.concurrent.ListenableFuture;

@UnstableApi
public class BaseActivity extends AppCompatActivity {
    private static final String TAG = "BaseActivity";

    private boolean localNetworkRequestOpen = false;
    private boolean downloadListenerRegistered = false;

    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        ThemeHelper.enableThemeSwitch(this);
        super.onCreate(savedInstanceState);
        initializeDownloader();
        checkBatteryOptimization();
        checkPermission();
    }

    @Override
    protected void onStart() {
        // Fragments start inside super.onStart(), and an observer that reaches the browser can run there, so the browser has to exist first.
        initializeBrowser();
        super.onStart();
        ThemeHelper.setNavigationBarColor(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (shouldAskNotificationPermission()) {
            DownloadUtil.getDownloadManager(this).addListener(downloadListener);
            downloadListenerRegistered = true;
        }
    }

    @Override
    protected void onPause() {
        unregisterDownloadListener();
        super.onPause();
    }

    private void unregisterDownloadListener() {
        if (!downloadListenerRegistered) return;
        downloadListenerRegistered = false;
        DownloadUtil.getDownloadManager(this).removeListener(downloadListener);
    }

    @Override
    protected void onStop() {
        releaseBrowser();
        super.onStop();
    }

    private void checkBatteryOptimization() {
        if (detectBatteryOptimization() && Preferences.askForOptimization()) {
            // Se muestra una sola vez; después se puede cambiar desde los ajustes del sistema.
            Preferences.dontAskForOptimization();
            showBatteryOptimizationDialog();
        }
    }

    private void checkPermission() {
        // Al arrancar solo se pide el permiso de red local (Android 17+), y solo si el servidor
        // está en la red local. El de notificaciones se pide al empezar la primera descarga:
        // la notificación de reproducción no lo necesita.
        if (LocalNetworkUtil.needsPermission(this, Preferences.getServer())) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.ACCESS_LOCAL_NETWORK}, 101);
            // Set after the call, since a recreate's repeat request is refused inside it with empty arrays while the first is still open.
            localNetworkRequestOpen = true;
        }
    }

    private final DownloadManager.Listener downloadListener = new DownloadManager.Listener() {
        @Override
        public void onDownloadChanged(@NonNull DownloadManager downloadManager, @NonNull Download download, @Nullable Exception finalException) {
            if (download.state == Download.STATE_QUEUED || download.state == Download.STATE_DOWNLOADING) {
                runOnUiThread(BaseActivity.this::askNotificationPermission);
            }
        }
    };

    private boolean shouldAskNotificationPermission() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !Preferences.wasNotificationPermissionAsked()
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
    }

    // Una sola vez por instalación, para avisar del progreso y del final de las descargas.
    private void askNotificationPermission() {
        if (!shouldAskNotificationPermission() || localNetworkRequestOpen) return;
        if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return;
        Preferences.setNotificationPermissionAsked();
        unregisterDownloadListener();
        ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 102);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 101) localNetworkRequestOpen = false;
    }

    protected boolean isLocalNetworkRequestOpen() {
        return localNetworkRequestOpen;
    }

    private boolean detectBatteryOptimization() {
        String packageName = getPackageName();
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        return !powerManager.isIgnoringBatteryOptimizations(packageName);
    }

    private void showBatteryOptimizationDialog() {
        BatteryOptimizationDialog dialog = new BatteryOptimizationDialog();
        dialog.show(getSupportFragmentManager(), null);
    }

    private void initializeBrowser() {
        mediaBrowserListenableFuture = new MediaBrowser.Builder(this, new SessionToken(this, new ComponentName(this, MediaService.class))).buildAsync();
    }

    private void releaseBrowser() {
        MediaBrowser.releaseFuture(mediaBrowserListenableFuture);
    }

    public ListenableFuture<MediaBrowser> getMediaBrowserListenableFuture() {
        return mediaBrowserListenableFuture;
    }

    private void initializeDownloader() {
        try {
            DownloadService.start(this, DownloaderService.class);
        } catch (IllegalStateException e) {
            DownloadService.startForeground(this, DownloaderService.class);
        }
    }
}
