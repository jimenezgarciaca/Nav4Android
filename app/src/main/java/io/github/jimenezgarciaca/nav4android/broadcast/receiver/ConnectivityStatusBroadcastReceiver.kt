package io.github.jimenezgarciaca.nav4android.broadcast.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity

@OptIn(markerClass = [UnstableApi::class])
class ConnectivityStatusBroadcastReceiver(private val activity: MainActivity) : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        if (ConnectivityManager.CONNECTIVITY_ACTION == intent.action) {
            val noConnectivity = intent.getBooleanExtra(ConnectivityManager.EXTRA_NO_CONNECTIVITY, false)
            activity.bind.offlineModeTextView.visibility = if (noConnectivity) View.VISIBLE else View.GONE
        }
    }
}
